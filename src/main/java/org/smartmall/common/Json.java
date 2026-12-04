package org.smartmall.common;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
@Component
public class Json {
    private final ObjectMapper mapper;
    public Json(ObjectMapper mapper) { this.mapper = mapper; }
    public <T> T convert(Object value, Class<T> type) { return mapper.convertValue(value, type); }
    public String write(Object value) {
        try { return mapper.writeValueAsString(value); } catch (Exception e) { throw new IllegalStateException("JSON serialization failed", e); }
    }
    public <T> T read(String value, Class<T> type) {
        try { return mapper.readValue(value, type); } catch (Exception e) { throw new IllegalArgumentException("Invalid JSON/schema", e); }
    }
}
