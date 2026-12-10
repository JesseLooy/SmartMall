package org.smartmall.seckill_service.controller;


import lombok.RequiredArgsConstructor;
import org.smartmall.common.ResponseResult;
import org.smartmall.order_coupon_service.DTO.SeckillPayRequest;
import org.smartmall.seckill_service.service.AliPayService;
import org.smartmall.seckill_service.service.CartService;
import org.smartmall.seckill_service.service.SecKillService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"", "/api"})
@RequiredArgsConstructor
public class SecKillController {

    private final SecKillService seckillService;
    private final AliPayService aliPayService;
    private final CartService cartService;

    @GetMapping("/seckill/list")
    public ResponseResult seckillList(@RequestParam(value = "couponId", required = false) Long couponId,
                                      @RequestParam(value = "userCouponId", required = false) String userCouponId) {
        // 参数就是作为某个couponId 可以使用的秒杀商品
        return seckillService.selectSecKillList();
    }
    @PostMapping("/seckill/create-random")
    public ResponseResult createRandomSeckill() {
        return seckillService.createRandomSeckill();
    }

    @GetMapping("/seckill/sec-checkout")
    public ResponseResult checkout(@RequestParam("seckillProductId") long productId) {
        return seckillService.selectSeckillProductById(Long.toString(productId));
    }

    @PostMapping("/seckill/{productId}")
    public ResponseResult purchase(@PathVariable long productId, @RequestAttribute("user_id") long userId) {
        return seckillService.purchase(Long.toString(productId), userId);
    }

    @PostMapping("/seckill/pay")
    public String pay(@RequestBody SeckillPayRequest request,
                      @RequestAttribute("user_id") long userId) {
        if (request.getOrderId() != null) {
            return aliPayService.startPayment(request.getOrderId(), userId);
        }
        String seckillKey = "seckill:order:" + request.getSeckillProductId() + ":" + userId;

        return aliPayService.checkoutAndPay(seckillKey, userId);
    }
    @GetMapping("/cart")
    public ResponseResult cart(@RequestParam("productId") String productId, @RequestAttribute("user_id") String userId) throws Exception {
        return ResponseResult.success(cartService.addToCart(Long.parseLong(productId), Long.parseLong(userId)));
    }

    @GetMapping("/cart/add")
    public ResponseResult addToCart(@RequestParam("productId") String productId, @RequestAttribute("user_id") String userId) throws Exception {
        return ResponseResult.success(cartService.addToCart(Long.parseLong(productId), Long.parseLong(userId)));
    }

    @GetMapping("/cart/del")
    public ResponseResult deleteFromCart(@RequestParam("productId") String productId, @RequestAttribute("user_id") String userId) throws Exception {
        return ResponseResult.success(cartService.deleteFromCart(Long.parseLong(productId), Long.parseLong(userId)));
    }

}
