package ru.prksp.practice8.order;

import java.net.URI;
import java.util.List;

import feign.FeignException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import ru.prksp.practice8.contracts.RequestIds;

@RestController
@RequestMapping("/api/orders")
class OrderController {
    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    record NewOrder(@Positive long productId, @Positive @Max(10000) int quantity,
                    @NotBlank @Size(max = 300) String address) {}

    private final OrderStore orders;
    private final SupplierClient suppliers;
    private final DeliveryClient deliveries;

    OrderController(OrderStore orders, SupplierClient suppliers, DeliveryClient deliveries) {
        this.orders = orders;
        this.suppliers = suppliers;
        this.deliveries = deliveries;
    }

    @GetMapping
    List<OrderStore.Order> list() {
        return orders.list();
    }

    @GetMapping("/{id}")
    OrderStore.Order get(@PathVariable long id) {
        return orders.get(id);
    }

    @PostMapping
    ResponseEntity<OrderStore.Order> create(@Valid @RequestBody NewOrder order,
            @RequestHeader(name = RequestIds.HEADER, required = false) String incomingId) {
        String requestId = RequestIds.normalize(incomingId);
        SupplierClient.Product product = suppliers.find(order.productId(), requestId);
        if (!product.available()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product unavailable");
        }
        OrderStore.Order saved = orders.create(product, order.quantity(), order.address().strip(), requestId);
        log.info("requestId={} order={} saved", requestId, saved.id());
        return ResponseEntity.created(URI.create("/api/orders/" + saved.id())).body(saved);
    }

    @GetMapping("/{id}/delivery")
    DeliveryClient.DeliveryView delivery(@PathVariable long id,
            @RequestHeader(name = RequestIds.HEADER, required = false) String incomingId) {
        orders.get(id);
        String requestId = RequestIds.normalize(incomingId);
        try {
            DeliveryClient.DeliveryView delivery = deliveries.findByOrder(id, requestId);
            log.info("requestId={} order={} delivery={} viaFeign", requestId, id, delivery.id());
            return delivery;
        } catch (FeignException.NotFound exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery not created yet", exception);
        } catch (FeignException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Delivery service unavailable", exception);
        }
    }
}
