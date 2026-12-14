package ru.prksp.practice8.delivery;

import java.time.Instant;

public record DeliveryEvent(long deliveryId, int version, Delivery.Status status, Instant occurredAt) {
}
