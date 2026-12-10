package org.smartmall.order_coupon_service.controller;

import org.smartmall.common.ResponseResult;
import org.smartmall.rpc.dto.Order;
import org.smartmall.order_coupon_service.service.OrderService;
import org.smartmall.rocketMQ.SeckillRestockConsumer;
import org.smartmall.seckill_service.service.AliPayService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/order", "/order"})
public class OrderController {
    @Autowired
    OrderService orderService;
    @Autowired
    AliPayService payments;
    @Autowired
    SeckillRestockConsumer restock;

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

    @PostMapping("/{id}/cancel")
    public ResponseResult<Order> cancel(@RequestAttribute("user_id") long userId, @PathVariable("id") long orderId) {
        Order order = payments.cancelByUser(orderId, userId);
        if ("CANCELED".equals(order.getStatus())) {
            restock.releaseCanceledOrder(orderId);
        }
        return ResponseResult.success(order);
    }
}
