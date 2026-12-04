package org.smartmall.order_coupon_service.controller;

import org.smartmall.common.ResponseResult;
import org.smartmall.rpc.dto.Order;
import org.smartmall.order_coupon_service.service.OrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/order", "/order"})
public class OrderController {
    @Autowired
    OrderService orderService;

    @GetMapping("/list")
    public ResponseResult a(@RequestAttribute("user_id") String userId,
                    @RequestParam(value = "status",required = false) String status) {
//        Long id = orderService.getId(userId);
//        return String.valueOf(id);
        if(status == null) {
            return ResponseResult.success(orderService.select(userId));
        }
        return ResponseResult.success(orderService.select(userId, status));
    }


    @GetMapping("/{id}")
    public Order getOrderByOrderId(@RequestAttribute("user_id") String userId, @PathVariable("id") String orderId){
        return orderService.getOrderByOrderId(userId, orderId);

    }
}
