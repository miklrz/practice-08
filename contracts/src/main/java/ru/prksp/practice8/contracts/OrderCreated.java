package ru.prksp.practice8.contracts;

import java.util.UUID;

public record OrderCreated(UUID eventId, long orderId, String address) {
    public static final String EXCHANGE = "orders.events";
    public static final String ROUTING_KEY = "order.created";
    public static final String DELIVERY_QUEUE = "delivery.order-created";

    public OrderCreated {
        if (eventId == null || orderId < 1 || address == null || address.isBlank() || address.length() > 300) {
            throw new IllegalArgumentException("Invalid OrderCreated event");
        }
    }
}
