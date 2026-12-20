package com.shop.order;

public interface OrderService {
    void createOrder(String item);
    String find(String id);
}
