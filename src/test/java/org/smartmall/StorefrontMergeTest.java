package org.smartmall;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.RedisFuture;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.async.RedisStreamAsyncCommands;
import io.lettuce.core.models.stream.ClaimedMessages;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.smartmall.common.Json;
import org.smartmall.order_coupon_service.entity.Coupon.CouponClaim;
import org.smartmall.order_coupon_service.service.CouponService.CouponClaimConsumer;
import org.smartmall.order_coupon_service.service.CouponService.CouponStreamRelay;
import org.smartmall.user_service.util.PasswordUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "spring.datasource.url=jdbc:h2:mem:checkout;MODE=MySQL;NON_KEYWORDS=USER")
class StorefrontMergeTest extends MallIntegrationTest {
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired CouponClaimConsumer couponConsumer;
    @Autowired Json json;
    @MockitoBean StringRedisTemplate redis;

    @DynamicPropertySource
    static void sandbox(DynamicPropertyRegistry properties) throws Exception {
        var keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        var pair = keys.generateKeyPair();
        properties.add("alipay.app-id", () -> "2021000000000000");
        properties.add("alipay.private-key", () -> Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()));
        properties.add("alipay.alipay-public-key", () -> Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        properties.add("alipay.gateway-url", () -> "https://sandbox.example.test/gateway.do");
    }

    @Test
    void pagesAndProtectedApisShareOnePort() {
        assertThat(http.getForEntity("/page/user/login", String.class).getBody()).contains("login-form");
        assertThat(http.getForEntity("/js/api-config.js", String.class).getBody()).contains("/api/user/login");
        assertThat(http.getForEntity("/evidence/index.html", String.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        var forged = new HttpHeaders();
        forged.set("user_id", "99");
        assertThat(http.exchange("/api/coupon/list", HttpMethod.GET, new HttpEntity<>(forged), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @SuppressWarnings("unchecked")
    void loginClaimCheckoutAndCreateSignedAlipayForm() {
        db.update("INSERT INTO `user`(id,user_id,username,password) VALUES(1,7,'buyer',?)",
                PasswordUtil.encode("fixture-password"));
        db.update("INSERT INTO coupon VALUES(15,1,DATEADD('DAY',-1,NOW()),DATEADD('DAY',1,NOW()),DATEADD('DAY',3,NOW()),20,1)");
        db.update("INSERT INTO product(product_id,product_name,price,stock,status) VALUES(11,'keyboard',99,20,1)");
        db.update("INSERT INTO seckill_activity VALUES(1,'sale',DATEADD('DAY',-1,NOW()),DATEADD('DAY',1,NOW()),1)");
        db.update("INSERT INTO seckill_product VALUES(51,1,11,19.90,20,1)");
        JsonNode login = http.postForObject("/api/user/login",
                Map.of("username","buyer","password","fixture-password"), JsonNode.class);
        assertThat(login.path("code").asInt()).isEqualTo(200);
        var headers = new HttpHeaders();
        headers.setBearerAuth(login.path("data").asText());
        headers.set("user_id", "999");

        var couponKeys = List.of(CouponClaim.stockKey(15), CouponClaim.STREAM);
        AtomicLong proposedId = new AtomicLong();
        headers.set("Idempotency-Key", "claim-1");
        when(redis.execute(any(RedisScript.class), eq(couponKeys),
                eq("15"), eq("7"), eq("claim-1"), anyString(), eq(""))).thenReturn(5L, 4L);
        when(redis.execute(any(RedisScript.class), eq(couponKeys),
                eq("15"), eq("7"), eq("claim-1"), anyString(), eq("0"))).thenAnswer(call -> {
            proposedId.set(Long.parseLong(call.<String>getArgument(5)));
            return 0L;
        });

        var claimed = http.exchange("/api/coupon/15/receive", HttpMethod.POST, new HttpEntity<>(headers), JsonNode.class);
        assertThat(claimed.getBody().path("data").path("status").asText()).isEqualTo("PROCESSING");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM user_coupon WHERE coupon_id=15", Integer.class)).isZero();

        long requestedAt = Instant.now().getEpochSecond();
        var claim = new CouponClaim(15, 7, "claim-1", proposedId.get(), requestedAt);
        couponConsumer.onMessage(json.write(claim));
        couponConsumer.onMessage(json.write(claim));
        var duplicate = http.exchange("/api/coupon/15/receive", HttpMethod.POST, new HttpEntity<>(headers), JsonNode.class);
        assertThat(duplicate.getBody().path("data").path("status").asText()).isEqualTo("RECEIVED");
        var result = http.exchange("/api/coupon/15/requests/claim-1", HttpMethod.GET,
                new HttpEntity<>(headers), JsonNode.class);
        assertThat(result.getBody().path("data").path("userCouponId").asText()).isEqualTo(Long.toString(proposedId.get()));
        // Even if Redis re-reserves the same request after a rollback, the original coupon remains authoritative.
        var reReserved = new CouponClaim(15, 7, "claim-1", proposedId.get() + 1, requestedAt);
        couponConsumer.onMessage(json.write(reReserved));
        assertThat(db.queryForList("SELECT user_id FROM user_coupon WHERE coupon_id=15", Long.class)).containsExactly(7L);
        assertThat(db.queryForObject("SELECT remain_stock FROM coupon WHERE coupon_id=15", Integer.class)).isEqualTo(19);
        verify(redis).execute(any(RedisScript.class), eq(List.of(CouponClaim.stockKey(15))),
                eq("request:7:claim-1"), eq("user:7"), eq(Long.toString(proposedId.get() + 1)), eq("19"));

        String mapping = "seckill:order:51:7";
        when(redis.execute(any(RedisScript.class), eq(List.of("seckill:product:51", mapping)), anyString())).thenReturn(0L);
        when(redis.opsForHash()).thenReturn(mock(org.springframework.data.redis.core.HashOperations.class));
        Map<String,String> cache = new HashMap<>();
        var connection = mock(RedisConnection.class);
        var strings = mock(RedisStringCommands.class);
        when(connection.stringCommands()).thenReturn(strings);
        when(strings.set(any(byte[].class), any(byte[].class))).thenAnswer(invocation -> {
            cache.put(new String(invocation.<byte[]>getArgument(0), StandardCharsets.UTF_8),
                    new String(invocation.<byte[]>getArgument(1), StandardCharsets.UTF_8));
            return true;
        });
        when(redis.executePipelined(any(RedisCallback.class))).thenAnswer(invocation -> {
            invocation.<RedisCallback<?>>getArgument(0).doInRedis(connection);
            return List.of();
        });
        var receipt = new SendResult();
        receipt.setSendStatus(SendStatus.SEND_OK);
        when(messages.syncSendDelayTimeSeconds(eq("seckill-order-topic:cancel"), anyString(), anyLong())).thenReturn(receipt);
        var checkout = http.exchange("/api/seckill/sec-checkout?seckillProductId=51", HttpMethod.GET,
                new HttpEntity<>(headers), JsonNode.class);
        assertThat(checkout.getBody().path("code").asInt()).isEqualTo(200);
        assertThat(cache.get(mapping)).startsWith("order:");
        verify(messages).syncSendDelayTimeSeconds("seckill-order-topic:cancel", cache.get(mapping) + "&" + mapping, 1);
        when(redis.execute(any(RedisScript.class), eq(List.of(mapping)))).thenReturn(cache.get(cache.get(mapping)));
        var pay = http.exchange("/api/seckill/pay", HttpMethod.POST,
                new HttpEntity<>(Map.of("seckillProductId",51), headers), String.class);
        assertThat(pay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pay.getBody()).contains("sandbox.example.test", "alipay.trade.page.pay", "sign",
                cache.get(mapping).substring("order:".length()), "19.90");
    }

    @Test
    void databaseRejectsExcessClaimsAndRollsBackFailedInserts() {
        db.update("""
                INSERT INTO coupon VALUES
                (21,1,DATEADD('DAY',-1,NOW()),DATEADD('DAY',1,NOW()),DATEADD('DAY',3,NOW()),1,1),
                (22,1,DATEADD('DAY',-1,NOW()),DATEADD('DAY',1,NOW()),DATEADD('DAY',3,NOW()),2,1)
                """);
        long now = Instant.now().getEpochSecond();
        couponConsumer.onMessage(json.write(new CouponClaim(21, 10, "first", 2101, now)));
        couponConsumer.onMessage(json.write(new CouponClaim(21, 11, "second", 2102, now)));
        assertThat(db.queryForObject("SELECT COUNT(*) FROM user_coupon WHERE coupon_id=21", Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT reason FROM coupon_claim_result WHERE request_id='second'", String.class))
                .isEqualTo("优惠券库存不足");

        // An insert failure after decrement must roll back the whole consumer transaction.
        assertThatThrownBy(() -> couponConsumer.onMessage(json.write(new CouponClaim(22, 12, "collision", 2101, now))))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(db.queryForObject("SELECT remain_stock FROM coupon WHERE coupon_id=22", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM coupon_claim_result WHERE request_id='collision'", Integer.class))
                .isZero();

        couponConsumer.onMessage(json.write(new CouponClaim(22, 12, "allowed", 2201, now)));
        couponConsumer.onMessage(json.write(new CouponClaim(22, 12, "over-limit", 2202, now)));
        assertThat(db.queryForObject("SELECT remain_stock FROM coupon WHERE coupon_id=22", Integer.class)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM user_coupon WHERE coupon_id=22", Integer.class)).isEqualTo(1);
    }

    @Test
    @SuppressWarnings("unchecked")
    void relayAcknowledgesOnlyAfterRocketMqConfirmsAndReclaimsPendingEntries() throws Exception {
        StringRedisTemplate streamRedis = mock(StringRedisTemplate.class);
        var connection = mock(RedisConnection.class);
        RedisStreamAsyncCommands<byte[], byte[]> nativeCommands = mock(RedisStreamAsyncCommands.class);
        when(connection.getNativeConnection()).thenReturn(nativeCommands);
        when(streamRedis.execute(any(RedisCallback.class))).thenAnswer(call ->
                call.<RedisCallback<?>>getArgument(0).doInRedis(connection));
        var groupCreated = completed("OK");
        when(nativeCommands.xgroupCreate(any(), any(), any())).thenReturn(groupCreated);

        var streamKey = bytes(CouponClaim.STREAM);
        var entry = new StreamMessage<>(streamKey, "1-0", Map.of(
                bytes("couponId"), bytes("15"), bytes("userId"), bytes("7"),
                bytes("requestId"), bytes("claim-1"), bytes("userCouponId"), bytes("720"),
                bytes("requestedAt"), bytes("1700000000")));
        var nonePending = completed(new ClaimedMessages<byte[], byte[]>("0-0", List.of()));
        var reclaimed = completed(new ClaimedMessages<>("0-0", List.of(entry)));
        when(nativeCommands.xautoclaim(any(), any())).thenReturn(nonePending, reclaimed);
        var oneFresh = completed(List.of(entry));
        var noneFresh = completed(List.<StreamMessage<byte[], byte[]>>of());
        when(nativeCommands.xreadgroup(any(), any(), any(XReadArgs.StreamOffset[].class)))
                .thenReturn(oneFresh, noneFresh);

        RocketMQTemplate broker = mock(RocketMQTemplate.class);
        var uncertain = new SendResult();
        uncertain.setSendStatus(SendStatus.FLUSH_DISK_TIMEOUT);
        var accepted = new SendResult();
        accepted.setSendStatus(SendStatus.SEND_OK);
        when(broker.syncSend(eq(CouponClaim.TOPIC), any(Message.class), eq(2000L)))
                .thenReturn(uncertain, accepted);

        CouponStreamRelay relay = new CouponStreamRelay(streamRedis, broker, new Json(new ObjectMapper()));
        relay.relay();
        verify(streamRedis, never()).execute(any(RedisScript.class), anyList(), anyString(), anyString());
        relay.relay();
        var sequence = inOrder(broker, streamRedis);
        sequence.verify(broker, times(2)).syncSend(eq(CouponClaim.TOPIC), any(Message.class), eq(2000L));
        sequence.verify(streamRedis).execute(argThat((RedisScript<Long> script) ->
                        script.getScriptAsString().contains("XACK")),
                eq(List.of(CouponClaim.STREAM)), eq(CouponClaim.GROUP), eq("1-0"));
    }

    @SuppressWarnings("unchecked")
    private static <T> RedisFuture<T> completed(T value) throws Exception {
        RedisFuture<T> future = mock(RedisFuture.class);
        when(future.await(anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(future.get()).thenReturn(value);
        return future;
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
