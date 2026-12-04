package dev.evidence.probe;

import java.time.*;
import java.util.*;
import java.net.*;
import java.net.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.evidence.contract.ProbeContract.*;

@Service
public class ProbeService {
    private final ObservationStore observations;private final JdbcTemplate db;private final StringRedisTemplate redis;
    private final ProbeProperties cfg;private final VectorSearch vector;private final ObjectMapper json;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofMillis(600)).followRedirects(HttpClient.Redirect.NEVER).build();
    public ProbeService(ObservationStore o,JdbcTemplate db,StringRedisTemplate r,ProbeProperties p,VectorSearch v,ObjectMapper j){observations=o;this.db=db;redis=r;cfg=p;vector=v;json=j;}
    public Snapshot query(String tool,Query query) {
        if(query==null||query.actor()==null||query.actor().length()>100||query.parameters()==null||query.parameters().size()>10)throw bad();
        if(tool.equals("PRODUCT"))return product(query);
        if(query.traceId()==null||query.traceId().isBlank())return customer(tool,query);
        if(!query.traceId().matches("[A-Za-z0-9_-]{3,128}"))throw bad();
        var binding=observations.binding(query.traceId()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<Fact> facts=new ArrayList<>();
        if(!Set.of("TRACE","REDIS","MYSQL","MQ","NACOS","GATEWAY","LOG","HEALTH","ORDER","PAYMENT").contains(tool))throw bad();
        facts.addAll(observations.facts(query.traceId(),tool.toLowerCase()));
        switch(tool) {
            case "REDIS" -> redisFacts(binding,facts);
            case "ORDER","PAYMENT" -> {
                var order=order(binding.orderId(),binding.userId());
                if(order.isPresent())facts.add(fact(tool.equals("ORDER")?"order.status":"payment.status",Objects.toString(order.get().get(tool.equals("ORDER")?"status":"paymentStatus")),"order-service"));
                else if(tool.equals("ORDER"))facts.add(fact("order.status","NOT_FOUND","order-service"));
            }
            case "NACOS" -> nacosFacts(binding,facts);
            default -> { /* Trace/MQ/MySQL/logs are historical instrumentation facts, never fabricated pings. */ }
        }
        return new Snapshot(cfg.sample() ? "PROBE_SAMPLE" : "LIVE_PROBE",query.traceId(),facts,Map.of());
    }
    private void redisFacts(ObservationStore.TraceBinding b,List<Fact> facts) {
        try {
            String ping;try(var connection=Objects.requireNonNull(redis.getConnectionFactory()).getConnection()){ping=connection.ping();}
            facts.add(fact("redis.ping","PONG".equals(ping)?"OK":"UNKNOWN","redis"));
            // Only attribute a live reservation to this trace after matching its cached order.
            if (b.orderId() != null && b.userId() != null) {
                String orderKey = "order:" + b.orderId();
                String cached = redis.opsForValue().get(orderKey);
                if (cached == null) return;
                var order = json.readTree(cached);
                if (!b.userId().equals(order.path("userId").asText())
                        || !b.orderId().equals(order.path("orderId").asText())) return;
                String item = order.path("seckillProductId").asText();
                if (item.isBlank()) return;
                Object stock = redis.opsForHash().get("seckill:product:" + item, "stock");
                if (stock != null) facts.add(fact("redis.stock", stock.toString(), "redis"));
                String mapping = redis.opsForValue().get("seckill:order:" + item + ":" + b.userId());
                if (orderKey.equals(mapping)) facts.add(fact("redis.reservation", "RESERVED", "redis"));
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException malformedOrder) {
            facts.add(fact("redis.orderCache", "UNREADABLE", "redis"));
        } catch(org.springframework.dao.QueryTimeoutException e) {facts.add(fact("redis.ping","TIMEOUT","redis"));
        } catch(org.springframework.data.redis.RedisConnectionFailureException e) {
            Throwable root=e;while(root.getCause()!=null)root=root.getCause();
            String status=root instanceof java.net.ConnectException&&Objects.toString(root.getMessage(),"").toLowerCase().contains("refused")?"CONNECTION_REFUSED":(root.getClass().getSimpleName().contains("Timeout")?"TIMEOUT":"UNREACHABLE");
            facts.add(fact("redis.ping",status,"redis"));
        }
    }
    private void nacosFacts(ObservationStore.TraceBinding b,List<Fact> facts) {
        if(cfg.nacosUrl()==null||cfg.nacosUrl().isBlank()||b.serviceName()==null)return;
        try {
            String query="serviceName="+encode(b.serviceName())+"&groupName="+encode(cfg.nacosGroup())+"&namespaceId="+encode(cfg.nacosNamespace())+"&healthyOnly=true";
            var req=HttpRequest.newBuilder(URI.create(cfg.nacosUrl()+"/nacos/v1/ns/instance/list?"+query)).timeout(Duration.ofMillis(900)).GET().build();
            var res=http.send(req,HttpResponse.BodyHandlers.ofInputStream());
            try(var in=res.body()) {
                if(res.statusCode()!=200)return;
                byte[] bytes=in.readNBytes(65537);if(bytes.length>65536)return;
                var hosts=json.readTree(bytes).path("hosts");if(hosts.isArray())facts.add(fact("nacos.healthyInstances",Integer.toString(hosts.size()),"nacos"));
            }
        } catch(InterruptedException e){Thread.currentThread().interrupt();}catch(Exception e){/* Missing direct probe is not equivalent to zero instances. */}
    }
    private Snapshot product(Query q) {
        double max;try{max=Double.parseDouble(q.parameters().getOrDefault("maxPrice","1000000"));if(!Double.isFinite(max)||max<0)throw bad();}catch(NumberFormatException e){throw bad();}
        String category=q.parameters().getOrDefault("category","");List<Integer> ids=List.of();String recall="SQL_FILTER";
        if(vector.enabled())try{ids=vector.search(q.parameters().getOrDefault("query",category),30);recall="PGVECTOR";}catch(Exception e){recall="SQL_FALLBACK";}
        String sql="SELECT product_id,name,category,price,description FROM ai_product_view WHERE price<=? AND (?='' OR category=?)";
        List<Object> args=new ArrayList<>(List.of(max,category,category));
        if(recall.equals("PGVECTOR")) {
            if(ids.isEmpty())return new Snapshot(source(),null,List.of(),Map.of("products",List.of(),"recall",recall));
            sql+=" AND product_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")";args.addAll(ids);
        }
        sql+=" ORDER BY price LIMIT 6";
        var products=db.query(sql,(r,n)->Map.<String,Object>of("productId",r.getInt(1),"name",r.getString(2),"category",r.getString(3),"price",r.getDouble(4),"description",Objects.toString(r.getString(5),"")),args.toArray());
        return new Snapshot(source(),null,List.of(),Map.of("products",products,"recall",recall));
    }
    private Snapshot customer(String tool,Query q) {
        if(Set.of("ORDER","PAYMENT").contains(tool)) {
            String id=q.parameters().getOrDefault("orderId","");
            var row=order(id,q.actor()).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
            Map<String,Object> data=new LinkedHashMap<>(row);data.put("message",tool.equals("ORDER")?"订单状态："+row.get("status"):"支付状态："+row.get("paymentStatus"));return new Snapshot(source(),null,List.of(),data);
        }
        if(tool.equals("COUPON"))return new Snapshot(source(),null,List.of(),Map.of("message","请检查券的门槛、适用商品与有效期；具体券的核查需要接入优惠券服务。"));
        if(tool.equals("AFTER_SALES"))return new Snapshot(source(),null,List.of(),Map.of("message","可以提供售后咨询；退款和退货申请须通过订单售后流程提交。"));
        throw bad();
    }
    private Optional<Map<String,Object>> order(String id,String user){if(id==null||user==null)return Optional.empty();return db.query("SELECT order_id,status,payment_status FROM ai_order_view WHERE order_id=? AND user_id=?",(r,n)->Map.<String,Object>of("orderId",r.getString(1),"status",r.getString(2),"paymentStatus",r.getString(3)),id,user).stream().findFirst();}
    public RecoveryReceipt recover(RecoveryCommand c) {
        if(!cfg.recoveryEnabled()||cfg.recoveryUrl()==null||cfg.recoveryUrl().isBlank())return new RecoveryReceipt(c.planId(),"DISABLED","真实恢复接口未启用");
        if(!"ROLLBACK_SECKILL_STOCK".equals(c.action())||c.planId()==null||!c.planId().startsWith("PLAN-")||c.digest()==null||c.digest().length()!=64)throw bad();
        try {
            var req=HttpRequest.newBuilder(URI.create(cfg.recoveryUrl())).timeout(Duration.ofMillis(1200)).header("Content-Type","application/json").header("X-Recovery-Token",cfg.recoveryToken()).header("Idempotency-Key",c.planId()).POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(c))).build();
            var res=http.send(req,HttpResponse.BodyHandlers.ofInputStream());try(var in=res.body()){if(res.statusCode()!=200)throw new java.io.IOException("Recovery unknown");byte[] bytes=in.readNBytes(16385);if(bytes.length>16384)throw new java.io.IOException("Response too large");return json.readValue(bytes,RecoveryReceipt.class);}
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT);}catch(Exception e){throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Recovery outcome unknown");}
    }
    public Map<String,Object> indexProduct(int productId)throws Exception {
        var data=db.query("SELECT name,category,description FROM ai_product_view WHERE product_id=?",(r,n)->r.getString(1)+" "+r.getString(2)+" "+r.getString(3),productId).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        vector.upsert(productId,data);return Map.of("productId",productId,"status","INDEXED");
    }
    private Fact fact(String metric,String actual,String service){return new Fact(metric,actual,"See evidence policy",service,Instant.now());}
    private String source(){return cfg.sample() ? "PROBE_SAMPLE" : "LIVE_PROBE";}
    private String encode(String s){return java.net.URLEncoder.encode(Objects.toString(s,""),java.nio.charset.StandardCharsets.UTF_8);}
    private ResponseStatusException bad(){return new ResponseStatusException(HttpStatus.BAD_REQUEST);}
}
