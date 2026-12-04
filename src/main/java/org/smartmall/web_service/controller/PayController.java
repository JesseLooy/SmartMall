package org.smartmall.web_service.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PayController {
    @GetMapping({"/pay/success", "/page/pay/success"})
    public String paySuccess() {
        return "pay-success";
    }
}
