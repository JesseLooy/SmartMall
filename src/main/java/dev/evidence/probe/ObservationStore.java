package dev.evidence.probe;

import java.time.*;
import java.util.*;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import dev.evidence.contract.ProbeContract.*;

@Repository
public class ObservationStore {
    private final JdbcTemplate db;
    public record TraceBinding(String traceId,String orderId,Long productId,String userId,String serviceName) {}
    public record Batch(String eventId,String traceId,String orderId,Long productId,String userId,String serviceName,List<Fact> facts) {}
    public ObservationStore(JdbcTemplate db){this.db=new JdbcTemplate(java.util.Objects.requireNonNull(db.getDataSource()));this.db.setQueryTimeout(1);}
    public Optional<TraceBinding> binding(String traceId){return db.query("SELECT trace_id,order_id,product_id,user_id,service_name FROM ai_business_trace WHERE trace_id=?",(r,n)->new TraceBinding(r.getString(1),r.getString(2),r.getObject(3,Long.class),r.getString(4),r.getString(5)),traceId).stream().findFirst();}
    @Transactional public void append(Batch b) {
        if(b.traceId()==null||!b.traceId().matches("[A-Za-z0-9_-]{3,128}")||b.eventId()==null||!b.eventId().matches("[A-Za-z0-9_-]{3,80}")||b.serviceName()==null||b.serviceName().length()>100||b.facts()==null||b.facts().isEmpty()||b.facts().size()>30)throw invalid();
        var old=binding(b.traceId());
        if(old.isEmpty())db.update("INSERT INTO ai_business_trace(trace_id,order_id,product_id,user_id,service_name) VALUES(?,?,?,?,?)",b.traceId(),b.orderId(),b.productId(),b.userId(),b.serviceName());
        else if(!Objects.equals(old.get().orderId(),b.orderId())||!Objects.equals(old.get().productId(),b.productId())||!Objects.equals(old.get().userId(),b.userId()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Trace binding is immutable");
        int index=0;
        for(Fact f:b.facts()) {
            if(f.metric()==null||!f.metric().matches("(trace|redis|mysql|mq|nacos|gateway|log|health|order|payment)\\.[A-Za-z0-9_]{1,60}")||f.actual()==null||f.actual().length()>2048||f.observedAt()==null||f.observedAt().isAfter(Instant.now().plusSeconds(5)))throw invalid();
            String id=b.eventId()+"-"+index++;
            if(Boolean.TRUE.equals(db.queryForObject("SELECT COUNT(*)>0 FROM ai_business_event WHERE event_id=?",Boolean.class,id)))continue;
            db.update("INSERT INTO ai_business_event(event_id,trace_id,metric,actual_value,expected_value,service_name,observed_at) VALUES(?,?,?,?,?,?,?)",id,b.traceId(),f.metric(),f.actual(),f.expected(),b.serviceName(),Timestamp.from(f.observedAt()));
        }
    }
    public List<Fact> facts(String traceId,String prefix) {
        return db.query("SELECT metric,actual_value,expected_value,service_name,observed_at FROM ai_business_event WHERE trace_id=? AND metric LIKE ? ORDER BY observed_at DESC LIMIT 60",(r,n)->new Fact(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getTimestamp(5).toInstant()),traceId,prefix+".%");
    }
    private ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid observation");}
}
