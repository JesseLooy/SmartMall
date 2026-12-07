package org.smartmall.order_coupon_service.controller;

import org.smartmall.common.ResponseResult;
import org.smartmall.order_coupon_service.service.CouponService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"", "/api"})
public class CouponController {

    @Autowired
    CouponService couponService;

    @GetMapping("/coupon/list")
    public ResponseResult couponList() {
        return ResponseResult.success(couponService.selectCouponList());
    }

    @PostMapping("/coupon/{id}/receive")
    public ResponseResult<CouponService.ClaimStatus> receiveCoupon(@PathVariable Long id,
            @RequestAttribute("user_id") Long userId,
            @RequestHeader(name = "Idempotency-Key", required = false) String requestId) {
        return couponService.receiveCoupon(userId, id, requestId);
    }

    @GetMapping("/coupon/{id}/requests/{requestId}")
    public ResponseResult<CouponService.ClaimStatus> claimStatus(@PathVariable Long id,
            @PathVariable String requestId, @RequestAttribute("user_id") Long userId) {
        return couponService.claimStatus(userId, id, requestId);
    }

    @GetMapping("/coupon/mine")
    public ResponseResult couponMine(@RequestParam("status") Integer status, @RequestAttribute("user_id") Long userId){

        return couponService.selectMyCoupons(userId, status);
    }
}
