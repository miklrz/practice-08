package ru.prksp.practice8.supplier;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import ru.prksp.practice8.contracts.RequestIds;

@RestController
class SupplierController {
    private static final Logger log = LoggerFactory.getLogger(SupplierController.class);

    record Supplier(long id, String name) {}
    record Product(long id, long supplierId, String name, BigDecimal unitPrice, boolean available) {}

    private final JdbcTemplate database;

    SupplierController(JdbcTemplate database) {
        this.database = database;
    }

    @GetMapping("/api/suppliers")
    List<Supplier> suppliers() {
        return database.query("SELECT id, name FROM suppliers ORDER BY id",
                (row, index) -> new Supplier(row.getLong("id"), row.getString("name")));
    }

    @GetMapping("/api/suppliers/products")
    List<Product> products() {
        return database.query("SELECT * FROM products ORDER BY id", SupplierController::mapProduct);
    }

    @GetMapping("/internal/products/{id}")
    Product product(@PathVariable long id,
                    @RequestHeader(name = RequestIds.HEADER, required = false) String requestId) {
        Product product = database.query("SELECT * FROM products WHERE id = ?", SupplierController::mapProduct, id)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
        log.info("requestId={} product={} available={}", RequestIds.normalize(requestId), id, product.available());
        return product;
    }

    private static Product mapProduct(ResultSet row, int index) throws SQLException {
        return new Product(row.getLong("id"), row.getLong("supplier_id"), row.getString("name"),
                row.getBigDecimal("unit_price"), row.getBoolean("available"));
    }
}
