package org.smartmall.seckill_service.service;

import com.alibaba.fastjson.JSON;
import com.alipay.api.AlipayClient;
import com.alipay.api.request.AlipayTradePagePayRequest;
import lombok.RequiredArgsConstructor;
import org.smartmall.rpc.dto.Order;
import org.smartmall.pay_service.pay.AlipayProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.smartmall.common.Json;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AliPayService {

    private final org.springframework.beans.factory.ObjectProvider<AlipayClient> alipayClient;
    private final AlipayProperties alipayProperties;
    private final StringRedisTemplate redisTemplate;
    private final Json orderJsonCodec;

    private static final DefaultRedisScript<String> GET_SECKILL_ORDER_SCRIPT;

    static {
        GET_SECKILL_ORDER_SCRIPT = new DefaultRedisScript<>();
        GET_SECKILL_ORDER_SCRIPT.setLocation(
                new ClassPathResource("lua/get_seckill_order.lua")
        );
        GET_SECKILL_ORDER_SCRIPT.setResultType(String.class);
    }
    public String checkoutAndPay(String key) throws Exception {
        String orderJson = redisTemplate.execute(
                GET_SECKILL_ORDER_SCRIPT,
                Collections.singletonList(key)
        );

        if (orderJson == null) {
            return null;
        }

        Order order = orderJsonCodec.read(
                orderJson,
                Order.class
        );

        // 2. 创建支付宝电脑网站支付请求
        AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();

        // 支付宝异步通知地址：支付宝服务器会 POST 到这个地址
        request.setNotifyUrl(alipayProperties.getNotifyUrl());

        // 支付成功后浏览器跳回的地址，带上 orderNo，方便页面查询订单状态
        String returnUrl = alipayProperties.getReturnUrl()
                + "?orderNo="
                + URLEncoder.encode(order.getOrderNo(), StandardCharsets.UTF_8);

        request.setReturnUrl(returnUrl);

        // 3. 支付宝业务参数
        Map<String, Object> bizContent = new HashMap<>();

        // 重点：out_trade_no 就是你自己系统里的订单号
        bizContent.put("out_trade_no", order.getOrderNo());

        // 支付金额，必须由服务器端计算，不能直接相信前端传来的金额
        bizContent.put("total_amount", order.getTotalAmount().toPlainString());

        // 订单标题
        bizContent.put("subject", "Redis商城订单-" + order.getOrderNo());
        // export JAVA_HOME=/www/server/java/jdk1.8.0_371

        // cd /usr/src/rocketMQ/rocketmq-all-5.5.0-bin-release/
        // nohup sh bin/mqbroker -n 127.0.0.1:9876 -c conf/broker.conf > ~/logs/rocketmq-broker.log 2>&1 &
        // 查看MQ 消息命令 sh bin/mqadmin printMsg -n 127.0.0.1:9876 -t seckill-stock-topic -d true


// nohup sh bin/mqbroker -n 127.0.0.1:9876 > /root/rocketmq-broker.log 2>&1 &
        //sh bin/mqadmin updateTopic -n 127.0.0.1:9876 -c DefaultCluster -t seckill-stock-topic
        // 电脑网站支付固定值
        bizContent.put("product_code", "FAST_INSTANT_TRADE_PAY");

        request.setBizContent(JSON.toJSONString(bizContent));

        // 4. 返回支付宝支付页面
        return alipayClient.getObject().pageExecute(request).getBody();
    }


}
