package org.smartmall.rocketMQ;

import lombok.RequiredArgsConstructor;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@RocketMQMessageListener(
        topic = "seckill-stock-topic",
        selectorExpression = "restock",
        accessKey = "${rocketmq.producer.access-key:}",
        secretKey = "${rocketmq.producer.secret-key:}",
        consumerGroup = "seckill-stock-group"
)
public class SeckillRestockConsumer implements RocketMQListener<String> {

    private final StringRedisTemplate redisTemplate;
    private final RocketMQTemplate rocketMQTemplate;
    private final OrderMapper orderMapper;
    @Override
    public void onMessage(String key) {
        System.out.println("key" + key);
        if(key.startsWith("order:")) dealWithCancelOrder(key);
        else dealWithSeckillActivityOver(key);
    }

    private void dealWithCancelOrder(String key) {
        String s = key.split(":")[1];
        System.out.println("取消订单: " + s);
        orderMapper.cancelOrder(s);
    }

    private void dealWithSeckillActivityOver(String key) {
        System.out.println("回收过期消耗的订单的库存: " + key);
        // 1. 获取过期时间
        Object expireTimeObj =
                redisTemplate.opsForHash()
                        .get(key, "expireTime");

        // Key不存在或者expireTime不存在
        if (expireTimeObj == null) {
            return;
        }

        long expireTime =
                Long.parseLong(expireTimeObj.toString());

        long now =
                System.currentTimeMillis();

        // 2. 已经过期
        if (now >= expireTime) {

            redisTemplate.delete(key);

            // TODO: 归还库存
            System.out.println(
                    "秒杀商品已过期，删除Redis Key: " + key
            );

            return;
        }

        // 3. 还没有过期
        long remainingMillis =
                expireTime - now;

        // 向上取整，避免提前触发
        long delaySeconds =
                (remainingMillis + 999) / 1000;

        delaySeconds =
                Math.max(delaySeconds, 1);

        // 4. 再发送一次延迟消息
        rocketMQTemplate.syncSendDelayTimeSeconds(
                "seckill-stock-topic:restock",
                key,
                delaySeconds
        );

        System.out.println(
                "尚未过期，剩余 "
                        + delaySeconds
                        + " 秒，再次发送延迟消息"
        );
    }
}
