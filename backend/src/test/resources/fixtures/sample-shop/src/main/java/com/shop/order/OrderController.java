package com.shop.order;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public void create() {
        orderService.createOrder("item-1");
    }

    @GetMapping("/{id}")
    public String get(@PathVariable String id) {
        return orderService.find(id);
    }
}
