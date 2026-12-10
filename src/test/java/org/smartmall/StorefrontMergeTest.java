package org.smartmall;

import com.alipay.api.AlipayClient;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradeCloseRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.response.AlipayTradeCloseResponse;
import com.alipay.api.response.AlipayTradeQueryResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.lettuce.core.RedisFuture;
import io.lettuce.core.StreamMessage;
import io.lettuce.core.XReadArgs;
import io.lettuce.core.api.async.RedisStreamAsyncCommands;
import io.lettuce.core.models.stream.ClaimedMessages;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.rocketmq.client.producer.SendResult;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.smartmall.common.Json;
import org.smartmall.order_coupon_service.entity.Coupon.CouponClaim;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.smartmall.pay_service.pay.AlipayProperties;
import org.smartmall.order_coupon_service.service.CouponService.CouponClaimConsumer;
import org.smartmall.order_coupon_service.service.CouponService.CouponStreamRelay;
import org.smartmall.order_coupon_service.trace.OrderMetrics;
import org.smartmall.order_coupon_service.trace.OrderTraceRedisStore;
import org.smartmall.rocketMQ.CancelOrderConsumer;
import org.smartmall.rocketMQ.SeckillRestockConsumer;
import org.smartmall.rpc.dto.Order;
import org.smartmall.seckill_service.service.AliPayService;
import org.smartmall.seckill_service.service.FaultInjector;
import org.smartmall.seckill_service.service.SecKillService;
import org.smartmall.seckill_service.service.SecKillService.SeckillStreamRelay;
import org.smartmall.user_service.util.PasswordUtil;
import org.smartmall.user_service.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.Message;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.LinkedMultiValueMap;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties =
        "spring.datasource.url=jdbc:h2:mem:checkout;MODE=MySQL;NON_KEYWORDS=USER")
@AutoConfigureMockMvc
class StorefrontMergeTest extends MallIntegrationTest {
    private static String notificationSigningKey;
    @Autowired TestRestTemplate http;
    @Autowired JdbcTemplate db;
    @Autowired CouponClaimConsumer couponConsumer;
    @Autowired Json json;
    @Autowired OrderMapper orderMapper;
    @Autowired SeckillRestockConsumer restockConsumer;
    @Autowired SecKillService seckillService;
    @Autowired MockMvc mvc;
    @Autowired JwtUtil tokens;
    @Autowired AlipayProperties alipay;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean StringRedisTemplate redis;

    @DynamicPropertySource
    static void sandbox(DynamicPropertyRegistry properties) throws Exception {
        var keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        var pair = keys.generateKeyPair();
        notificationSigningKey = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        properties.add("alipay.app-id", () -> "2021000000000000");
        properties.add("alipay.seller-id", () -> "2088000000000000");
        properties.add("alipay.notify-url", () -> "https://mall.example.test/pay/notify");
        properties.add("alipay.private-key", () -> notificationSigningKey);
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
        db.update("INSERT INTO seckill_activity(activity_id,activity_name,start_time,end_time,status) VALUES(1,'sale',DATEADD('DAY',-1,NOW()),DATEADD('DAY',1,NOW()),1)");
        db.update("INSERT INTO seckill_product(seckill_product_id,activity_id,product_id,seckill_price,seckill_stock,limit_per_user) VALUES(51,1,11,19.90,20,1)");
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

        String mappingKey = "seckill:order:51:7";
        var hashes = mock(HashOperations.class);
        when(redis.opsForHash()).thenReturn(hashes);
        when(hashes.get("seckill:product:51", "stock")).thenReturn("20");
        Map<String, String> orders = new HashMap<>();
        when(redis.execute(any(RedisScript.class), argThat((List<String> keys) ->
                        keys.size() == 4 && keys.get(1).equals(mappingKey)), anyString(), anyString()))
                .thenAnswer(call -> {
                    List<String> keys = call.getArgument(1);
                    assertThat(keys.get(3)).isEqualTo("seckill:order:outbox");
                    String orderBody = call.getArgument(2);
                    String existingOrder = orders.get(mappingKey);
                    if (existingOrder != null) {
                        return List.of(4L, orders.get(existingOrder));
                    }
                    if (orderBody.isEmpty()) {
                        // An activity cached by the previous version has stock and no product snapshot.
                        return List.of(6L);
                    }
                    assertThat(call.<String>getArgument(3)).contains("keyboard");
                    orders.put(mappingKey, keys.get(2));
                    orders.put(keys.get(2), orderBody);
                    return List.of(0L);
                });
        var checkout = http.exchange("/api/seckill/sec-checkout?seckillProductId=51", HttpMethod.GET,
                new HttpEntity<>(headers), JsonNode.class);
        assertThat(checkout.getBody().path("code").asInt()).isEqualTo(200);
        assertThat(checkout.getBody().path("data").path("seckillStock").asInt()).isEqualTo(20);
        assertThat(orders).isEmpty();
        var purchase = http.exchange("/api/seckill/51", HttpMethod.POST, new HttpEntity<>(headers), JsonNode.class);
        assertThat(purchase.getBody().path("code").asInt()).isEqualTo(200);
        JsonNode reserved = purchase.getBody().path("data");
        String orderId = reserved.path("orderId").asText();
        assertThat(orderId).isNotBlank();
        assertThat(reserved.path("orderStatus").asText()).isEqualTo("PENDING");
        assertThat(orders.get(mappingKey)).isEqualTo("order:" + orderId);
        verify(messages, never()).syncSendDelayTimeSeconds(eq("seckill-order-topic:cancel"), anyString(), anyLong());

        var retry = http.exchange("/api/seckill/51", HttpMethod.POST,
                new HttpEntity<>(headers), JsonNode.class);
        assertThat(retry.getBody().path("code").asInt()).isEqualTo(200);
        assertThat(retry.getBody().path("data").path("orderId").asText()).isEqualTo(orderId);
        assertThat(orders).hasSize(2);

        var detail = http.exchange("/api/order/" + orderId, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertThat(detail.getBody().path("orderId").asText()).isEqualTo(orderId);
        assertThat(orderMapper.getOrderById(orderId).getPaymentFormIssued()).isFalse();

        var pay = http.exchange("/api/payment/create", HttpMethod.POST,
                new HttpEntity<>(Map.of("orderId", orderId), headers), String.class);
        assertThat(pay.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(pay.getBody()).contains("sandbox.example.test", "alipay.trade.page.pay", "sign",
                orderId, "19.90", "time_expire");
        assertThat(orderMapper.getOrderById(orderId).getPaymentFormIssued()).isTrue();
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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void seckillRelayRetriesUnconfirmedSendsWithTheSamePayload(boolean activityClose) throws Exception {
        StringRedisTemplate streamRedis = mock(StringRedisTemplate.class);
        var connection = mock(RedisConnection.class);
        RedisStreamAsyncCommands<byte[], byte[]> commands = mock(RedisStreamAsyncCommands.class);
        when(connection.getNativeConnection()).thenReturn(commands);
        when(streamRedis.execute(any(RedisCallback.class))).thenAnswer(call ->
                call.<RedisCallback<?>>getArgument(0).doInRedis(connection));
        var groupCreated = completed("OK");
        when(commands.xgroupCreate(any(), any(), any())).thenReturn(groupCreated);

        String stream = "seckill:order:outbox";
        var fields = activityClose
                ? Map.of(bytes("activityStockKey"), bytes("seckill:product:51"), bytes("expireTime"), bytes("0"))
                : Map.of(bytes("orderKey"), bytes("order:720"), bytes("mappingKey"), bytes("seckill:order:51:7"));
        var entry = new StreamMessage<>(bytes(stream), "1-0", fields);
        var reclaimed = completed(new ClaimedMessages<>("0-0", List.of(entry)));
        var nonePending = completed(new ClaimedMessages<byte[], byte[]>("0-0", List.of()));
        when(commands.xautoclaim(any(), any())).thenReturn(nonePending, reclaimed);
        var oneFresh = completed(List.of(entry));
        var noneFresh = completed(List.<StreamMessage<byte[], byte[]>>of());
        when(commands.xreadgroup(any(), any(), any(XReadArgs.StreamOffset[].class))).thenReturn(oneFresh, noneFresh);

        RocketMQTemplate broker = mock(RocketMQTemplate.class);
        var uncertain = new SendResult();
        uncertain.setSendStatus(SendStatus.FLUSH_DISK_TIMEOUT);
        var accepted = new SendResult();
        accepted.setSendStatus(SendStatus.SEND_OK);
        String topic = activityClose ? "seckill-stock-topic:restock" : "seckill-order-topic:cancel";
        String payload = activityClose ? "seckill:product:51" : "order:720&seckill:order:51:7";
        when(broker.syncSendDelayTimeSeconds(topic, payload, 1))
                .thenThrow(new IllegalStateException("Broker unavailable")).thenReturn(uncertain, accepted);

        var relay = new SeckillStreamRelay(streamRedis, broker, new FaultInjector(),
                new OrderMetrics(new SimpleMeterRegistry()), mock(OrderTraceRedisStore.class), seckillService);
        relay.relay();
        relay.relay();
        verify(streamRedis, never()).execute(any(RedisScript.class), anyList(), anyString(), anyString());

        relay.relay();
        var sequence = inOrder(broker, streamRedis);
        sequence.verify(broker, times(3)).syncSendDelayTimeSeconds(topic, payload, 1);
        sequence.verify(streamRedis).execute(argThat((RedisScript<Long> script) ->
                        script.getScriptAsString().contains("XACK")),
                eq(List.of(stream)), eq("seckill-order-relay"), eq("1-0"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void duplicateCancelCheckResumesAfterTheNextSendFails() throws InterruptedException {
        String orderKey = "order:720";
        String mappingKey = "seckill:order:51:7";
        String payload = orderKey + "&" + mappingKey;
        var price = new BigDecimal("19.90");
        var order = Order.builder().orderId(720L).orderNo("720").userId(7L)
                .seckillProductId("51").productId(11L).quantity(1).seckillPrice(price)
                .totalAmount(price).discountAmount(BigDecimal.ZERO).payAmount(price)
                .status("PENDING").payType("ALIPAY").expireTime(LocalDateTime.now().minusMinutes(1)).build();
        var values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(orderKey)).thenReturn(json.write(order));

        var redisson = mock(RedissonClient.class);
        var lock = mock(RLock.class);
        when(redisson.getLock("lock:" + orderKey)).thenReturn(lock);
        when(lock.tryLock(1, TimeUnit.SECONDS)).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        var accepted = new SendResult();
        accepted.setSendStatus(SendStatus.SEND_OK);
        when(messages.syncSendDelayTimeSeconds("seckill-stock-topic:restock", orderKey, 1))
                .thenThrow(new IllegalStateException("Broker unavailable")).thenReturn(accepted);

        var consumer = new CancelOrderConsumer(redis, messages, orderMapper, json, redisson, new FaultInjector(),
                new OrderMetrics(new SimpleMeterRegistry()), mock(OrderTraceRedisStore.class));
        assertThatThrownBy(() -> consumer.onMessage(payload)).hasMessageContaining("Broker unavailable");
        assertThat(db.queryForObject("SELECT COUNT(*) FROM order_info WHERE order_id=720", Integer.class))
                .isEqualTo(1);

        consumer.onMessage(payload);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM order_info WHERE order_id=720", Integer.class))
                .isEqualTo(1);
        verify(messages, times(2)).syncSendDelayTimeSeconds("seckill-stock-topic:restock", orderKey, 1);
    }

    @Test
    @Transactional
    void randomActivityRequiresAdmin() throws Exception {
        mvc.perform(post("/api/seckill/create-random").with(user("buyer").roles("USER")).with(csrf()))
                .andExpect(status().isForbidden());
        for (long productId = 190; productId < 195; productId++) {
            db.update("INSERT INTO product(product_id, price, stock, status) VALUES (?, 19.90, 30, 1)", productId);
        }
        mvc.perform(post("/api/seckill/create-random").with(user("admin").roles("ADMIN")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @SuppressWarnings("unchecked")
    void retriesOnlyUnfinishedStockPreparationWhenRedisFailsMidActivity() {
        for (long productId = 200; productId < 205; productId++) {
            db.update("INSERT INTO product(product_id, price, stock, status) VALUES (?, 19.90, 30, 1)", productId);
        }
        var startingStock = new HashMap<Long, Integer>();
        db.query("SELECT product_id, stock FROM product WHERE status = 1", row -> {
            startingStock.put(row.getLong("product_id"), row.getInt("stock"));
        });
        seckillService.createRandomSeckill();
        var taskIds = db.queryForList("""
                SELECT seckill_product_id FROM seckill_stock_preparation ORDER BY seckill_product_id
                """, Long.class);
        assertThat(taskIds).hasSizeGreaterThanOrEqualTo(3);
        var allocations = db.query("""
                SELECT t.seckill_product_id, p.product_id, p.stock, sp.seckill_stock
                FROM seckill_stock_preparation t
                JOIN seckill_product sp ON sp.seckill_product_id = t.seckill_product_id
                JOIN product p ON p.product_id = sp.product_id
                """, (row, number) -> {
                    assertThat(row.getInt("stock") + row.getInt("seckill_stock"))
                            .isEqualTo(startingStock.get(row.getLong("product_id")));
                    return row.getLong("seckill_product_id");
                });
        assertThat(allocations).containsExactlyInAnyOrderElementsOf(taskIds);

        long failedId = taskIds.get(1);
        String failedKey = "seckill:product:" + failedId;
        var failureInjected = new AtomicBoolean();
        when(redis.execute(any(RedisScript.class), anyList(), anyString(), anyString(), anyString()))
                .thenAnswer(call -> {
                    List<String> keys = call.getArgument(1);
                    if (keys.getFirst().equals(failedKey) && failureInjected.compareAndSet(false, true)) {
                        throw new IllegalStateException("Redis response lost");
                    }
                    return 1L;
                });

        seckillService.preparePendingActivityStock();
        assertThat(db.queryForList("SELECT seckill_product_id FROM seckill_stock_preparation", Long.class))
                .containsExactly(failedId);
        db.update("UPDATE seckill_stock_preparation SET next_attempt_at = CURRENT_TIMESTAMP");
        seckillService.preparePendingActivityStock();

        assertThat(db.queryForList("SELECT seckill_product_id FROM seckill_stock_preparation", Long.class)).isEmpty();
        for (long id : taskIds) {
            verify(redis, times(id == failedId ? 2 : 1)).execute(any(RedisScript.class),
                    eq(List.of("seckill:product:" + id, "seckill:order:outbox")), anyString(), anyString(), anyString());
        }
    }

    @Test
    void verifiesAlipayNotificationsAndAcceptsDuplicateSuccess() throws Exception {
        insertStockOrder(1790, 176, 155, 1, "PENDING");
        var fields = new HashMap<>(Map.of("app_id", alipay.getAppId(), "seller_id", alipay.getSellerId(),
                "out_trade_no", "1790", "trade_no", "alipay-test-1790", "trade_status", "TRADE_SUCCESS",
                "total_amount", "1.00"));
        assertThat(notify(fields, true)).isEqualTo("failure");
        fields.put("total_amount", "19.90");
        assertThat(notify(fields, false)).isEqualTo("failure");
        assertThat(orderMapper.getOrderById("1790").getStatus()).isEqualTo("PENDING");
        assertThat(notify(fields, true)).isEqualTo("success");
        assertThat(notify(fields, true)).isEqualTo("success");
        var paid = orderMapper.getOrderById("1790");
        assertThat(paid.getStatus()).isEqualTo("PAID");
        assertThat(paid.getAlipayTradeNo()).isEqualTo("alipay-test-1790");
    }

    @Test
    @SuppressWarnings("unchecked")
    void retainsStockWhenCloseIsUncertainAndThenRecognizesPayment() throws Exception {
        insertStockOrder(1791, 176, 155, 1, "PENDING");
        orderMapper.markPaymentFormIssued(1791);
        var gateway = mock(AlipayClient.class);
        ObjectProvider<AlipayClient> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(gateway);

        var waiting = new AlipayTradeQueryResponse();
        waiting.setCode("10000");
        waiting.setOutTradeNo("1791");
        waiting.setTradeStatus("WAIT_BUYER_PAY");
        var paid = new AlipayTradeQueryResponse();
        paid.setCode("10000");
        paid.setOutTradeNo("1791");
        paid.setTradeStatus("TRADE_SUCCESS");
        paid.setTradeNo("alipay-test-1791");
        paid.setTotalAmount("19.90");
        var unknownClose = new AlipayTradeCloseResponse();
        unknownClose.setCode("40004");
        when(gateway.execute(any(AlipayTradeQueryRequest.class))).thenReturn(waiting, paid);
        when(gateway.execute(any(AlipayTradeCloseRequest.class))).thenReturn(unknownClose);

        var payments = new AliPayService(provider, alipay, orderMapper, transactions, redis, json);
        assertThat(payments.cancelExpiredOrder(1791).getStatus()).isEqualTo("PENDING");
        assertThat(payments.cancelExpiredOrder(1791).getStatus()).isEqualTo("PAID");
        verify(gateway).execute(any(AlipayTradeCloseRequest.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void paymentCallbackCommitsWhileCancellationWaitsForAlipay() throws Exception {
        long orderId = 1793;
        insertStockOrder(orderId, 176, 155, 1, "PENDING");
        orderMapper.markPaymentFormIssued(orderId);
        var gateway = mock(AlipayClient.class);
        ObjectProvider<AlipayClient> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(gateway);
        var waiting = new AlipayTradeQueryResponse();
        waiting.setCode("10000");
        waiting.setOutTradeNo("1793");
        waiting.setTradeStatus("WAIT_BUYER_PAY");
        var closed = new AlipayTradeCloseResponse();
        closed.setCode("10000");
        closed.setOutTradeNo("1793");
        var closeStarted = new CountDownLatch(1);
        var finishClose = new CountDownLatch(1);
        when(gateway.execute(any(AlipayTradeQueryRequest.class))).thenReturn(waiting);
        when(gateway.execute(any(AlipayTradeCloseRequest.class))).thenAnswer(call -> {
            closeStarted.countDown();
            assertThat(finishClose.await(10, TimeUnit.SECONDS)).isTrue();
            return closed;
        });

        var payments = new AliPayService(provider, alipay, orderMapper, transactions, redis, json);
        try (var executor = Executors.newFixedThreadPool(2)) {
            try {
                var cancellation = executor.submit(() -> payments.cancelExpiredOrder(orderId));
                assertThat(closeStarted.await(4, TimeUnit.SECONDS)).isTrue();
                var callback = executor.submit(() -> notify(Map.of(
                        "app_id", alipay.getAppId(), "seller_id", alipay.getSellerId(),
                        "out_trade_no", "1793", "trade_no", "alipay-test-1793",
                        "trade_status", "TRADE_SUCCESS", "total_amount", "19.90"), true));
                assertThat(callback.get(4, TimeUnit.SECONDS)).isEqualTo("success");
                assertThat(orderMapper.getOrderById("1793").getStatus()).isEqualTo("PAID");
                finishClose.countDown();
                assertThat(cancellation.get(4, TimeUnit.SECONDS).getStatus()).isEqualTo("PAID");
            } finally {
                finishClose.countDown();
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void expiryMessageFailsFastOnOrderLockAndReturnsStockOnRedelivery() {
        seedStockAllocation(180, 160);
        insertStockOrder(1794, 180, 160, 1, "PENDING");
        when(redis.execute(any(RedisScript.class),
                eq(List.of("seckill:product:160", "seckill:restock:order:1794")), eq("1"))).thenReturn(0L);

        try (var executor = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                orderMapper.lockByOrderId(1794);
                var attempt = executor.submit(() -> restockConsumer.onMessage("order:1794"));
                assertThatThrownBy(() -> attempt.get(1, TimeUnit.SECONDS))
                        .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(DataAccessException.class);
            });
        }
        assertThat(orderMapper.getOrderById("1794").getStatus()).isEqualTo("PENDING");
        assertThat(productStock(180)).isEqualTo(90);

        restockConsumer.onMessage("order:1794");
        restockConsumer.onMessage("order:1794");
        assertThat(orderMapper.getOrderById("1794").getStatus()).isEqualTo("CANCELED");
        assertThat(productStock(180)).isEqualTo(91);
    }

    @Test
    @SuppressWarnings("unchecked")
    void ownerCanCancelByOrderIdAndRestockOnlyOnce() {
        seedStockAllocation(178, 158);
        insertStockOrder(1792, 178, 158, 1, "PENDING");
        var headers = new HttpHeaders();
        headers.setBearerAuth(tokens.generateToken(8L, "different-user"));
        assertThat(http.exchange("/api/order/1792/cancel", HttpMethod.POST, new HttpEntity<>(headers),
                JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        when(redis.execute(any(RedisScript.class), eq(List.of("seckill:product:158", "seckill:restock:order:1792")),
                eq("1"))).thenReturn(0L);
        headers.setBearerAuth(tokens.generateToken(7L, "owner"));
        for (int attempt = 0; attempt < 2; attempt++) {
            var result = http.exchange("/api/order/1792/cancel", HttpMethod.POST, new HttpEntity<>(headers), JsonNode.class);
            assertThat(result.getBody().path("data").path("status").asText()).isEqualTo("CANCELED");
        }
        assertThat(productStock(178)).isEqualTo(91);
        var canceled = http.exchange("/api/order/list?status=CANCELLED", HttpMethod.GET, new HttpEntity<>(headers),
                JsonNode.class);
        assertThat(canceled.getBody().path("data").toString()).contains("\"orderId\":\"1792\"");
    }

    private String notify(Map<String, String> fields, boolean signed) throws Exception {
        String payload = new TreeMap<>(fields).entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining("&"));
        var form = new LinkedMultiValueMap<String, String>();
        fields.forEach(form::add);
        form.add("sign_type", "RSA2");
        form.add("sign", signed ? AlipaySignature.rsaSign(payload, notificationSigningKey, "UTF-8", "RSA2") : "invalid");
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        return http.postForObject("/pay/notify", new HttpEntity<>(form, headers), String.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void seckillRestocksCanceledReservationsAndReturnsOnlyUnusedStockAtClose() {
        long productId = 171;
        long seckillProductId = 151;
        String stockKey = "seckill:product:" + seckillProductId;
        String firstMarker = "seckill:restock:order:1720";
        String lateMarker = "seckill:restock:order:1721";
        seedStockAllocation(productId, seckillProductId);
        insertStockOrder(1720, productId, seckillProductId, 2, "PENDING");
        insertStockOrder(1721, productId, seckillProductId, 3, "PENDING");
        insertStockOrder(1722, productId, seckillProductId, 1, "PAID");

        when(redis.execute(any(RedisScript.class), eq(List.of(stockKey, firstMarker)), eq("2"))).thenReturn(1L);
        when(redis.execute(any(RedisScript.class), eq(List.of(stockKey)))).thenReturn(6L);
        when(redis.execute(any(RedisScript.class), eq(List.of(stockKey, lateMarker)), eq("3"))).thenReturn(0L);

        restockConsumer.onMessage("order:1720");
        restockConsumer.onMessage("order:1720");
        assertThat(productStock(productId)).isEqualTo(90);
        assertThat(orderMapper.getOrderById("1720").getStatus()).isEqualTo("CANCELED");
        verify(redis).execute(any(RedisScript.class), eq(List.of(stockKey, firstMarker)), eq("2"));

        restockConsumer.onMessage(stockKey);
        restockConsumer.onMessage(stockKey);
        assertThat(productStock(productId)).isEqualTo(96);
        verify(redis).execute(any(RedisScript.class), eq(List.of(stockKey)));

        restockConsumer.onMessage("order:1721");
        restockConsumer.onMessage("order:1721");
        restockConsumer.onMessage("order:1722");
        assertThat(productStock(productId)).isEqualTo(99);
        assertThat(orderMapper.getOrderById("1722").getStatus()).isEqualTo("PAID");
        verify(redis).execute(any(RedisScript.class), eq(List.of(stockKey, lateMarker)), eq("3"));
        verify(redis, never()).execute(any(RedisScript.class),
                eq(List.of(stockKey, "seckill:restock:order:1722")), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void seckillOrderRetryAfterActivityCloseDoesNotReturnStockTwice() {
        long productId = 173;
        long seckillProductId = 152;
        String stockKey = "seckill:product:" + seckillProductId;
        String markerKey = "seckill:restock:order:1730";
        seedStockAllocation(productId, seckillProductId);
        insertStockOrder(1730, productId, seckillProductId, 2, "PENDING");

        when(redis.execute(any(RedisScript.class), eq(List.of(stockKey, markerKey)), eq("2")))
                .thenThrow(new IllegalStateException("Redis reply lost after the increment")).thenReturn(1L);
        when(redis.execute(any(RedisScript.class), eq(List.of(stockKey)))).thenReturn(10L);

        assertThatThrownBy(() -> restockConsumer.onMessage("order:1730")).hasMessageContaining("Redis reply lost");
        assertThat(orderMapper.getOrderById("1730").getStatus()).isEqualTo("CANCELED");
        verify(redis, never()).delete(markerKey);

        restockConsumer.onMessage(stockKey);
        restockConsumer.onMessage("order:1730");
        restockConsumer.onMessage("order:1730");
        assertThat(productStock(productId)).isEqualTo(100);
        verify(redis, times(2)).execute(any(RedisScript.class), eq(List.of(stockKey, markerKey)), eq("2"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void freezesStockOnlyAfterExpiryAndKeepsSnapshotUntilMysqlCommits() {
        long productId = 174;
        long seckillProductId = 153;
        String stockKey = "seckill:product:" + seckillProductId;
        db.update("INSERT INTO seckill_product(seckill_product_id, product_id, seckill_stock) VALUES (?, ?, 10)",
                seckillProductId, productId);
        when(redis.execute(any(RedisScript.class), eq(List.of(stockKey)))).thenReturn(-4L, 3L, 3L);
        var accepted = new SendResult();
        accepted.setSendStatus(SendStatus.SEND_OK);
        when(messages.syncSendDelayTimeSeconds("seckill-stock-topic:restock", stockKey, 4)).thenReturn(accepted);

        restockConsumer.onMessage(stockKey);
        verify(messages).syncSendDelayTimeSeconds("seckill-stock-topic:restock", stockKey, 4);
        assertThatThrownBy(() -> restockConsumer.onMessage(stockKey)).hasMessageContaining("Missing product");
        verify(redis, never()).delete(stockKey);

        db.update("INSERT INTO product(product_id, stock) VALUES (?, 90)", productId);
        restockConsumer.onMessage(stockKey);
        restockConsumer.onMessage(stockKey);
        assertThat(productStock(productId)).isEqualTo(93);
        verify(redis, times(3)).execute(any(RedisScript.class), eq(List.of(stockKey)));
    }

    private void seedStockAllocation(long productId, long seckillProductId) {
        db.update("INSERT INTO product(product_id, stock) VALUES (?, 90)", productId);
        db.update("INSERT INTO seckill_product(seckill_product_id, product_id, seckill_stock) VALUES (?, ?, 10)",
                seckillProductId, productId);
    }

    private void insertStockOrder(long orderId, long productId, long seckillProductId, int quantity, String status) {
        var price = new BigDecimal("19.90");
        var total = price.multiply(BigDecimal.valueOf(quantity));
        orderMapper.insert(Order.builder().orderId(orderId).orderNo(Long.toString(orderId)).userId(7L)
                .seckillProductId(Long.toString(seckillProductId)).productId(productId).quantity(quantity)
                .seckillPrice(price).totalAmount(total).discountAmount(BigDecimal.ZERO).payAmount(total)
                .status(status).payType("ALIPAY").paymentFormIssued(false)
                .expireTime(LocalDateTime.now().minusMinutes(1)).build());
    }

    private int productStock(long productId) {
        return db.queryForObject("SELECT stock FROM product WHERE product_id = ?", Integer.class, productId);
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
