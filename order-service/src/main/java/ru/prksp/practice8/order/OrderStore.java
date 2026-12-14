package ru.prksp.practice8.order;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import ru.prksp.practice8.contracts.OrderCreated;

@Repository
class OrderStore {
    record Order(long id, long productId, String product, int quantity, BigDecimal unitPrice,
                 BigDecimal amount, String address) {}
    record Pending(OrderCreated event, String requestId) {}

    private final JdbcTemplate database;

    OrderStore(JdbcTemplate database) {
        this.database = database;
    }

    List<Order> list() {
        return database.query("SELECT * FROM orders ORDER BY id", OrderStore::mapOrder);
    }

    Order get(long id) {
        return database.query("SELECT * FROM orders WHERE id = ?", OrderStore::mapOrder, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
    }

    @Transactional
    public Order create(SupplierClient.Product product, int quantity, String address, String requestId) {
        BigDecimal amount = product.unitPrice().multiply(BigDecimal.valueOf(quantity));
        Order order = database.queryForObject("""
                INSERT INTO orders (product_id, product, quantity, unit_price, amount, address)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING *
                """, OrderStore::mapOrder, product.id(), product.name(), quantity, product.unitPrice(), amount, address);
        database.update("""
                INSERT INTO order_outbox (event_id, order_id, address, request_id) VALUES (?, ?, ?, ?)
                """, UUID.randomUUID(), order.id(), address, requestId);
        return order;
    }

    List<Pending> pending() {
        return database.query("""
                SELECT event_id, order_id, address, request_id FROM order_outbox
                WHERE sent_at IS NULL
                ORDER BY next_attempt_at, event_id
                LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new Pending(new OrderCreated(row.getObject("event_id", UUID.class),
                row.getLong("order_id"), row.getString("address")), row.getString("request_id")));
    }

    void markPublished(UUID eventId) {
        database.update("UPDATE order_outbox SET sent_at = now() WHERE event_id = ?", eventId);
    }

    void moveToBack(UUID eventId) {
        database.update("UPDATE order_outbox SET next_attempt_at = now() WHERE event_id = ?", eventId);
    }

    private static Order mapOrder(ResultSet row, int index) throws SQLException {
        return new Order(row.getLong("id"), row.getLong("product_id"), row.getString("product"),
                row.getInt("quantity"), row.getBigDecimal("unit_price"), row.getBigDecimal("amount"),
                row.getString("address"));
    }
}
