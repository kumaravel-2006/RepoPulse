package com.shop.order;

import com.shop.payment.PaymentService;
import com.shop.util.PriceUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final PaymentService paymentService;
    private final OrderRepository orderRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Override
    public void createOrder(String item) {
        validate(item);
        PriceUtil.round(10.5);
        paymentService.charge(item);
        orderRepository.save(new Order());
        kafkaTemplate.send("order-created", item);
    }

    @Override
    public String find(String id) {
        orderRepository.findById(1L);
        return id;
    }

    private void validate(String item) {
        if (item == null) {
            throw new IllegalArgumentException("item required");
        }
    }
}
