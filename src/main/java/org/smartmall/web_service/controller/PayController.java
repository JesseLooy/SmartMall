package org.smartmall.web_service.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.smartmall.order_coupon_service.DTO.SeckillPayRequest;
import org.smartmall.seckill_service.service.AliPayService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.util.HashMap;
import java.util.Map;

@Controller
@RequiredArgsConstructor
@Slf4j
public class PayController {
    private final AliPayService payments;

    @GetMapping({"/pay/success", "/page/pay/success"})
    public String paySuccess() {
        return "pay-success";
    }

    @PostMapping("/api/payment/create")
    @ResponseBody
    public String createPayment(@RequestBody SeckillPayRequest request, @RequestAttribute("user_id") long userId) {
        if (request.getOrderId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少订单号");
        }
        return payments.startPayment(request.getOrderId(), userId);
    }

    @PostMapping(path = {"/pay/notify", "/api/payment/notify"}, produces = MediaType.TEXT_PLAIN_VALUE)
    @ResponseBody
    public String paymentNotice(@RequestParam MultiValueMap<String, String> params) {
        Map<String, String> fields = new HashMap<>();
        for (var param : params.entrySet()) {
            if (param.getValue().size() != 1) {
                return "failure";
            }
            fields.put(param.getKey(), param.getValue().getFirst());
        }
        try {
            return payments.acceptNotification(fields) ? "success" : "failure";
        } catch (RuntimeException failure) {
            log.warn("Alipay payment notification could not be committed", failure);
            return "failure";
        }
    }
}
