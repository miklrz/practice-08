package ru.prksp.practice8.order;

import java.math.BigDecimal;
import java.time.Duration;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import ru.prksp.practice8.contracts.RequestIds;

@Component
class SupplierClient {
    private static final Logger log = LoggerFactory.getLogger(SupplierClient.class);

    record Product(long id, String name, BigDecimal unitPrice, boolean available) {}

    private final RestClient client;
    private final CircuitBreaker circuit;

    SupplierClient(@LoadBalanced RestClient.Builder builder) {
        client = builder.baseUrl("http://supplier-service").build();
        circuit = CircuitBreaker.of("supplier", CircuitBreakerConfig.custom()
                .minimumNumberOfCalls(3)
                .slidingWindowSize(3)
                .failureRateThreshold(100)
                .waitDurationInOpenState(Duration.ofSeconds(4))
                .permittedNumberOfCallsInHalfOpenState(1)
                .ignoreExceptions(HttpClientErrorException.NotFound.class)
                .build());
        circuit.getEventPublisher().onStateTransition(event ->
                log.info("supplierCircuit={}", event.getStateTransition()));
    }

    Product find(long productId, String requestId) {
        try {
            return circuit.executeSupplier(() -> findWithRetry(productId, requestId));
        } catch (HttpClientErrorException.NotFound exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found", exception);
        } catch (CallNotPermittedException | RestClientException exception) {
            log.warn("requestId={} supplierUnavailable={} circuit={}", requestId,
                    exception.getClass().getSimpleName(), circuit.getState());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Supplier unavailable", exception);
        }
    }

    private Product findWithRetry(long productId, String requestId) {
        try {
            return fetch(productId, requestId);
        } catch (ResourceAccessException | HttpServerErrorException | IllegalStateException exception) {
            log.info("requestId={} retryingSupplier product={}", requestId, productId);
            try {
                return fetch(productId, requestId);
            } catch (IllegalStateException unavailable) {
                throw new RestClientException("No supplier instance available", unavailable);
            }
        }
    }

    private Product fetch(long productId, String requestId) {
        Product product = client.get().uri("/internal/products/{id}", productId)
                .header(RequestIds.HEADER, requestId)
                .retrieve().body(Product.class);
        if (product == null || product.id() != productId || product.name() == null
                || product.unitPrice() == null || product.unitPrice().signum() <= 0) {
            throw new RestClientException("Invalid supplier response");
        }
        return product;
    }
}
