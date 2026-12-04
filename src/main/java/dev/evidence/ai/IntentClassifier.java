package dev.evidence.ai;

import java.util.*;
import org.springframework.stereotype.Component;
import static dev.evidence.ai.Domain.*;

@Component
public class IntentClassifier {
    private final ModelGateway model;
    public IntentClassifier(ModelGateway model){this.model=model;}
    public record Output(Intent intent) {}
    public IntentDecision classify(String message,Session session,CallContext c) {
        var output=model.structured(c,"intent","{\"intent\":\"PRODUCT_RECOMMEND|ORDER_QUERY|PAYMENT_QUERY|COUPON_QUERY|AFTER_SALES|SYSTEM_DIAGNOSIS|FAQ\"}",
            Map.of("message",message,"previousIntent",session.lastIntent(),"summary",session.summary(),
                "recentMessages",session.messages().stream().skip(Math.max(0,session.messages().size()-4)).map(m->Map.of("role",m.role(),"content",m.content().substring(0,Math.min(200,m.content().length())))).toList()),Output.class,x->x!=null&&x.intent()!=null);
        if(output.isPresent())return new IntentDecision(output.get().intent(),"LLM");
        String s=message.toLowerCase();Intent intent;
        if(has(s,"traceid","链路","系统故障","诊断","服务挂","系统异常"))intent=Intent.SYSTEM_DIAGNOSIS;
        else if(has(s,"退款","退货","售后","维修"))intent=Intent.AFTER_SALES;
        else if(has(s,"优惠券","满减","用券"))intent=Intent.COUPON_QUERY;
        else if(has(s,"支付","付款","扣款"))intent=Intent.PAYMENT_QUERY;
        else if(has(s,"订单","发货","物流","快递"))intent=Intent.ORDER_QUERY;
        else if(has(s,"推荐","手机","电脑","鼠标","显示器","键盘","耳机","便宜","预算"))intent=Intent.PRODUCT_RECOMMEND;
        else if(has(s,"它","这个","那个","还有","这款","再")||s.matches("\\d{4,20}"))intent=session.lastIntent();
        else intent=Intent.FAQ;
        return new IntentDecision(intent,"RULE_FALLBACK");
    }
    static boolean has(String s,String... words){return Arrays.stream(words).anyMatch(s::contains);}
}
