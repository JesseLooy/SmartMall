package dev.evidence.ai;

import org.smartmall.common.Json;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.slf4j.LoggerFactory;

@Service
public class TraceRecorder {
    private final DocumentStore store; private final Json json;
    public record Trace(String aiTraceId,String businessTraceId,String actor,String intent,Instant startedAt) {}
    public TraceRecorder(DocumentStore store,Json json) { this.store=store;this.json=json; }
    public Domain.CallContext begin(String traceId,String actor,String intent) {
        String id="AI-"+UUID.randomUUID();
        store.create("trace",id,actor,new Trace(id,traceId,actor,intent,Instant.now()));
        event(id,"REQUEST",intent,Map.of("businessTraceId",Objects.toString(traceId,"")));
        return new Domain.CallContext(id,traceId,actor);
    }
    public void event(String id,String type,String name,Object payload) {
        Object safe=sanitize(json.convert(payload,Object.class));
        store.jdbc().update("INSERT INTO ai_event(ai_trace_id,event_type,event_name,payload,created_at) VALUES(?,?,?,?,?)",id,type,name,json.write(safe),OffsetDateTime.now(ZoneOffset.UTC));
        LoggerFactory.getLogger(TraceRecorder.class).info("aiTraceId={} event={} name={}",id,type,name);
    }
    public List<Map<String,Object>> replay(String id) {
        store.require("trace",id,Trace.class);
        return store.jdbc().query("SELECT id,event_type,event_name,payload,created_at FROM ai_event WHERE ai_trace_id=? ORDER BY id",(r,n)->{
            Map<String,Object> row=new LinkedHashMap<>(); row.put("sequence",r.getLong(1));row.put("type",r.getString(2));row.put("name",r.getString(3));row.put("data",json.read(r.getString(4),Object.class));row.put("timestamp",r.getObject(5,OffsetDateTime.class));return row;
        },id);
    }
    private Object sanitize(Object value) {
        if(value instanceof Map<?,?> m) {
            Map<String,Object> out=new LinkedHashMap<>();m.forEach((k,v)->{
                String key=k.toString();boolean usage=Set.of("promptTokens","completionTokens","tokenCount").contains(key)&&(v==null||v instanceof Number);
                boolean credential=key.matches("(?i).*(password|authorization|secret|token|cookie|api.?key).*");
                out.put(key,credential&&!usage?"[REDACTED]":sanitize(v));
            });return out;
        }
        if(value instanceof List<?> l) return l.stream().limit(50).map(this::sanitize).toList();
        if(value instanceof String s) return s.substring(0,Math.min(2048,s.length())).replaceAll("(?i)(Bearer\\s+)[A-Za-z0-9._-]+","$1[REDACTED]");
        return value;
    }
}
