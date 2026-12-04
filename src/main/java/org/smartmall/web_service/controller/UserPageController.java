package org.smartmall.web_service.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
@RequestMapping({"/page/user", "/user"})
public class UserPageController {

    @GetMapping("/coupons")
    public String coupons() {
        return "coupons";
    }

    @GetMapping("/customer-service")
    public String customerService() {
        return "customer-service";
    }

    @GetMapping("/index")
    public String index() {
        return "index";
    }
    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/my-coupons")
    public String myCoupons() {
        return "my-coupons";
    }

    @GetMapping("/order-detail")
    public String orderDetail() {
        return "order-detail";
    }

    @GetMapping("/orders")
    public String orders() {
        return "orders";
    }

    @GetMapping("/register")
    public String register() {
        return "register";
    }


    @GetMapping("/seckill")
    public String seckill() {
        return "seckill";
    }

    @GetMapping("/seckill-detail")
    public String seckillDetail() {
        return "seckill-detail";
    }

    @GetMapping("/seckill-result")
    public String seckillResult() {
        return "seckill-result";
    }

    @GetMapping("/after-sale-detail")
    public String afterSaleDetail() {
        return "after-sale-detail";
    }
}
