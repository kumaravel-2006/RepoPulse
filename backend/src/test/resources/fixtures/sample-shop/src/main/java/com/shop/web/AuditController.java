package com.shop.web;

import com.shop.order.OrderRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuditController {

    private final OrderRepository orderRepository;

    public AuditController(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @GetMapping("/audit")
    public long count() {
        return orderRepository.count();
    }
}
