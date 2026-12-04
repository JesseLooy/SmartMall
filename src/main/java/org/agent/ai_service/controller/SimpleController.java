package org.agent.ai_service.controller;

import org.smartmall.common.ResponseResult;
import org.agent.ai_service.service.AiChatService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@RestController
public class SimpleController {

    @Autowired
    AiChatService aiChatService;

    @GetMapping({"/chat", "/ai/chat"})
    public ResponseResult chat(@RequestParam("msg") String msg) {
        return aiChatService.distributeWork(msg);
    }

    @PostMapping("/ai/chat")
    public ResponseResult chatPost(@RequestBody ChatRequest request) {
        return aiChatService.distributeWork(request.msg());
    }

    public record ChatRequest(String msg) {}
}
