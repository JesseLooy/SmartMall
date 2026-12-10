package org.smartmall.seckill_service.service;

import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradeCloseRequest;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import lombok.extern.slf4j.Slf4j;
import org.smartmall.common.Json;
import org.smartmall.order_coupon_service.mapper.OrderMapper;
import org.smartmall.pay_service.pay.AlipayProperties;
import org.smartmall.rpc.dto.Order;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class AliPayService {
    private static final ZoneId ALIPAY_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter ALIPAY_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final RedisScript<String> GET_RESERVED_ORDER =
            RedisScript.of(new ClassPathResource("lua/get_seckill_order.lua"), String.class);

    private final ObjectProvider<AlipayClient> alipayClient;
    private final AlipayProperties properties;
    private final OrderMapper orders;
    private final TransactionTemplate transactions;
    private final StringRedisTemplate redis;
    private final Json json;

    public AliPayService(ObjectProvider<AlipayClient> alipayClient, AlipayProperties properties,
                         OrderMapper orders, PlatformTransactionManager transactionManager,
                         StringRedisTemplate redis, Json json) {
        this.alipayClient = alipayClient;
        this.properties = properties;
        this.orders = orders;
        this.transactions = new TransactionTemplate(transactionManager);
        this.redis = redis;
        this.json = json;
    }

    public String checkoutAndPay(String mappingKey, long userId) {
        String cached = redis.execute(GET_RESERVED_ORDER, List.of(mappingKey));
        if (cached == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "请先提交订单");
        }
        Order order = ownedOrder(json.read(cached, Order.class), userId);
        orders.persistReservation(order);
        return startPayment(order.getOrderId(), userId);
    }

    public String startPayment(long orderId, long userId) {
        return transactions.execute(tx -> {
            Order order = ownedOrder(orders.lockByOrderId(orderId), userId);
            if (!"PENDING".equals(order.getStatus()) || expired(order)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "该订单已无法付款");
            }
            if (!StringUtils.hasText(properties.getNotifyUrl()) || !StringUtils.hasText(properties.getSellerId())) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "支付宝商户或通知地址未配置");
            }

            var request = new AlipayTradePagePayRequest();
            request.setNotifyUrl(properties.getNotifyUrl());
            request.setReturnUrl(UriComponentsBuilder.fromUriString(properties.getReturnUrl())
                    .queryParam("orderId", order.getOrderId())
                    .queryParam("orderNo", URLEncoder.encode(order.getOrderNo(), StandardCharsets.UTF_8))
                    .build(true).toUriString());
            request.setBizContent(json.write(Map.of(
                    "out_trade_no", order.getOrderNo(),
                    "total_amount", order.getPayAmount().toPlainString(),
                    "subject", "Redis商城订单-" + order.getOrderNo(),
                    "product_code", "FAST_INSTANT_TRADE_PAY",
                    "time_expire", order.getExpireTime().atZone(ZoneId.systemDefault())
                            .withZoneSameInstant(ALIPAY_ZONE).format(ALIPAY_TIME))));
            try {
                String form = alipayClient.getObject().pageExecute(request).getBody();
                if (!StringUtils.hasText(form)) {
                    throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "支付宝未生成支付表单");
                }
                orders.markPaymentFormIssued(orderId);
                return form;
            } catch (AlipayApiException failure) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "无法生成支付宝支付表单", failure);
            }
        });
    }

    public boolean acceptNotification(Map<String, String> fields) {
        String orderNo = fields.get("out_trade_no");
        if (!StringUtils.hasText(orderNo) || !StringUtils.hasText(properties.getSellerId())
                || !properties.getSellerId().equals(fields.get("seller_id"))
                || !StringUtils.hasText(properties.getAppId())
                || !properties.getAppId().equals(fields.get("app_id"))) {
            return false;
        }
        try {
            if (!AlipaySignature.rsaCheckV1(fields, properties.getAlipayPublicKey(),
                    properties.getCharset(), properties.getSignType())) {
                return false;
            }
        } catch (AlipayApiException failure) {
            log.warn("Cannot verify Alipay notification for order {}", orderNo);
            return false;
        }
        if (!isPaidStatus(fields.get("trade_status"))) {
            return true;
        }
        return Boolean.TRUE.equals(transactions.execute(tx -> confirmPaid(orders.lockByOrderNo(orderNo),
                fields.get("trade_no"), fields.get("total_amount"))));
    }

    public Order cancelExpiredOrder(long orderId) {
        return cancel(orderId, null);
    }

    public Order cancelByUser(long orderId, long userId) {
        return cancel(orderId, userId);
    }

    private Order cancel(long orderId, Long userId) {
        boolean checkExpiry = userId == null;
        Order snapshot = transactions.execute(tx -> {
            Order order = lockForCancellation(orderId, checkExpiry);
            if (!checkExpiry) {
                ownedOrder(order, userId);
            }
            if (order != null && "PENDING".equals(order.getStatus())
                    && (!checkExpiry || expired(order)) && Boolean.FALSE.equals(order.getPaymentFormIssued())) {
                markCanceled(order);
            }
            return order;
        });
        if (snapshot == null || !"PENDING".equals(snapshot.getStatus())
                || Boolean.FALSE.equals(snapshot.getPaymentFormIssued()) || (checkExpiry && !expired(snapshot))) {
            return snapshot;
        }

        // The gateway can be slow. Recheck local state under a new row lock before writing the result.
        TradeCheck check = checkAlipayTrade(snapshot);
        if (check.state() == TradeState.UNKNOWN) {
            return orders.getOrderById(Long.toString(orderId));
        }
        return transactions.execute(tx -> {
            Order current = lockForCancellation(orderId, checkExpiry);
            if (current == null || !"PENDING".equals(current.getStatus())) {
                return current;
            }
            if (check.state() == TradeState.PAID) {
                if (!confirmPaid(current, check.tradeNo(), check.amount())) {
                    log.warn("Alipay query returned an unmatched payment for order {}", current.getOrderNo());
                }
            } else {
                markCanceled(current);
            }
            return current;
        });
    }

    private Order lockForCancellation(long orderId, boolean fromExpiryMessage) {
        // A lock failure from the expiry path propagates to RocketMQ for redelivery.
        return fromExpiryMessage ? orders.tryLockByOrderId(orderId) : orders.lockByOrderId(orderId);
    }

    private void markCanceled(Order order) {
        if (orders.cancelOrder(order.getOrderId().toString()) != 1) {
            throw new IllegalStateException("Order state changed while locked: " + order.getOrderId());
        }
        order.setStatus("CANCELED");
    }

    private enum TradeState { UNKNOWN, UNPAYABLE, PAID }

    private record TradeCheck(TradeState state, String tradeNo, String amount) {
        private static final TradeCheck UNKNOWN = new TradeCheck(TradeState.UNKNOWN, null, null);
        private static final TradeCheck UNPAYABLE = new TradeCheck(TradeState.UNPAYABLE, null, null);
    }

    private TradeCheck checkAlipayTrade(Order order) {
        var query = new AlipayTradeQueryRequest();
        String businessOrder = json.write(Map.of("out_trade_no", order.getOrderNo()));
        query.setBizContent(businessOrder);
        try {
            var client = alipayClient.getObject();
            var result = client.execute(query);
            if (result == null) {
                return TradeCheck.UNKNOWN;
            }
            if (!result.isSuccess()) {
                // An issued form with the recorded absolute deadline cannot start payment after expiry.
                boolean expiredWithoutTrade = "ACQ.TRADE_NOT_EXIST".equals(result.getSubCode())
                        && Boolean.TRUE.equals(order.getPaymentFormIssued()) && expired(order);
                return expiredWithoutTrade ? TradeCheck.UNPAYABLE : TradeCheck.UNKNOWN;
            }
            if (!order.getOrderNo().equals(result.getOutTradeNo())) {
                return TradeCheck.UNKNOWN;
            }
            String status = result.getTradeStatus();
            if (isPaidStatus(status)) {
                return new TradeCheck(TradeState.PAID, result.getTradeNo(), result.getTotalAmount());
            }
            if ("TRADE_CLOSED".equals(status)) {
                return TradeCheck.UNPAYABLE;
            }
            if ("WAIT_BUYER_PAY".equals(status)) {
                var close = new AlipayTradeCloseRequest();
                close.setBizContent(businessOrder);
                var closed = client.execute(close);
                if (closed != null && closed.isSuccess() && order.getOrderNo().equals(closed.getOutTradeNo())) {
                    return TradeCheck.UNPAYABLE;
                }
            }
        } catch (AlipayApiException failure) {
            log.warn("Alipay trade state remains unknown for order {}", order.getOrderNo());
        }
        return TradeCheck.UNKNOWN;
    }

    private boolean confirmPaid(Order order, String tradeNo, String amount) {
        if (order == null || !StringUtils.hasText(tradeNo) || !matchesAmount(order, amount)) {
            return false;
        }
        if ("PAID".equals(order.getStatus())) {
            return tradeNo.equals(order.getAlipayTradeNo());
        }
        if (!"PENDING".equals(order.getStatus())
                || orders.markPaid(order.getOrderId(), tradeNo, LocalDateTime.now()) != 1) {
            return false;
        }
        order.setStatus("PAID");
        order.setAlipayTradeNo(tradeNo);
        return true;
    }

    private static boolean matchesAmount(Order order, String amount) {
        try {
            return amount != null && order.getPayAmount().compareTo(new BigDecimal(amount)) == 0;
        } catch (NumberFormatException failure) {
            return false;
        }
    }

    private static Order ownedOrder(Order order, long userId) {
        if (order == null || !Long.valueOf(userId).equals(order.getUserId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "订单不存在");
        }
        return order;
    }

    private static boolean expired(Order order) {
        return !LocalDateTime.now().isBefore(order.getExpireTime());
    }

    private static boolean isPaidStatus(String status) {
        return "TRADE_SUCCESS".equals(status) || "TRADE_FINISHED".equals(status);
    }
}
