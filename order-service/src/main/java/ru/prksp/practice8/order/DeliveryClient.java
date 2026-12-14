package ru.prksp.practice8.order;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import ru.prksp.practice8.contracts.RequestIds;

@FeignClient(name = "delivery-service")
interface DeliveryClient {
    record DeliveryView(long id, long orderId, String status, int version) {}

    @GetMapping("/internal/deliveries/by-order/{id}")
    DeliveryView findByOrder(@PathVariable("id") long orderId, @RequestHeader(RequestIds.HEADER) String requestId);
}
