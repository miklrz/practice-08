package ru.prksp.practice8.delivery;

import java.time.OffsetDateTime;

import io.r2dbc.spi.Readable;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.prksp.practice8.contracts.OrderCreated;

@Repository
class DeliveryRepository {
    private final DatabaseClient database;

    DeliveryRepository(DatabaseClient database) {
        this.database = database;
    }

    Flux<Delivery> findAll() {
        return database.sql("SELECT * FROM deliveries ORDER BY id")
                .map(DeliveryRepository::mapDelivery)
                .all();
    }

    Mono<Delivery> find(long id) {
        return database.sql("SELECT * FROM deliveries WHERE id = :id")
                .bind("id", id)
                .map(DeliveryRepository::mapDelivery)
                .one();
    }

    Mono<Delivery> findByOrder(long orderId) {
        return database.sql("SELECT * FROM deliveries WHERE order_id = :orderId")
                .bind("orderId", orderId)
                .map(DeliveryRepository::mapDelivery)
                .one();
    }

    Mono<Delivery> insert(OrderCreated event) {
        return database.sql("""
                INSERT INTO deliveries (order_id, address, status, version)
                VALUES (:orderId, :address, 'CREATED', 1)
                ON CONFLICT (order_id) DO NOTHING
                RETURNING *
                """)
                .bind("orderId", event.orderId())
                .bind("address", event.address())
                .map(DeliveryRepository::mapDelivery)
                .one();
    }

    Mono<Long> updateStatus(Delivery updated) {
        return database.sql("""
                UPDATE deliveries SET status = :status, version = :version
                WHERE id = :id AND version = :previousVersion
                """)
                .bind("id", updated.id())
                .bind("status", updated.status().name())
                .bind("version", updated.version())
                .bind("previousVersion", updated.version() - 1)
                .fetch().rowsUpdated();
    }

    Mono<Void> insertEvent(Delivery delivery) {
        return database.sql("""
                INSERT INTO delivery_events (delivery_id, version, status) VALUES (:id, :version, :status)
                """)
                .bind("id", delivery.id())
                .bind("version", delivery.version())
                .bind("status", delivery.status().name())
                .fetch().rowsUpdated().then();
    }

    Mono<DeliveryEvent> findEvent(long id, int version) {
        return database.sql("""
                SELECT status, occurred_at FROM delivery_events
                WHERE delivery_id = :id AND version = :version
                """)
                .bind("id", id)
                .bind("version", version)
                .map(row -> new DeliveryEvent(id, version, readStatus(row),
                        row.get("occurred_at", OffsetDateTime.class).toInstant()))
                .one();
    }

    private static Delivery mapDelivery(Readable row) {
        return new Delivery(row.get("id", Long.class), row.get("order_id", Long.class),
                row.get("address", String.class),
                readStatus(row), row.get("version", Integer.class));
    }

    private static Delivery.Status readStatus(Readable row) {
        return Delivery.Status.valueOf(row.get("status", String.class));
    }
}
