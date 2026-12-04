package dev.evidence.ai;

import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;

@Component
public class TokenBudget {
    private final AppProperties cfg;
    public TokenBudget(AppProperties cfg){this.cfg=cfg;}
    /** UTF-8 byte count is a deliberately conservative approximation, not model tokenizer usage. */
    public int estimate(String text){return text.getBytes(StandardCharsets.UTF_8).length;}
    public String clip(String text,int budget) {
        if(text==null)return "";
        StringBuilder out=new StringBuilder();int n=0;
        for(int i=0;i<text.length();) { int cp=text.codePointAt(i);String s=new String(Character.toChars(cp));int size=estimate(s);if(n+size>Math.max(0,budget))break;out.append(s);n+=size;i+=Character.charCount(cp); }
        return out.toString();
    }
    public String prompt(String system,String payload,int schemaEstimate) {
        int available=cfg.maxContextTokens()-cfg.maxOutputTokens()-estimate(system)-schemaEstimate-512;
        if(available<256)throw new IllegalArgumentException("Prompt/schema exceeds budget");
        // Never cut structured JSON in half. Caller must summarize/select facts instead.
        if(estimate(payload)>available)throw new IllegalArgumentException("Payload exceeds prompt budget");
        return payload;
    }
}
