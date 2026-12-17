package com.yug.gateway.admin;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yug.gateway.client.HeaderRuleService;
import com.yug.gateway.client.HeaderRuleService.HeaderRuleResponse;
import com.yug.gateway.client.HeaderRuleService.HeaderRulesRequest;

import jakarta.validation.Valid;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/admin/clients/{clientId}/header-rules")
public class AdminHeaderRuleController {

    private final HeaderRuleService service;

    public AdminHeaderRuleController(HeaderRuleService service) {
        this.service = service;
    }

    @GetMapping
    public Flux<HeaderRuleResponse> list(@PathVariable Long clientId) {
        return service.list(clientId);
    }

    /** Replaces all header rules of the client with the given list. */
    @PutMapping
    public Flux<HeaderRuleResponse> replace(@PathVariable Long clientId,
                                            @Valid @RequestBody HeaderRulesRequest request) {
        return service.replaceAll(clientId, request.rules());
    }
}
