package ru.prksp.practice8.delivery;

import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.prksp.practice8.contracts.RequestIds;

@RestController
class DeliveryController {
    private static final Logger log = LoggerFactory.getLogger(DeliveryController.class);

    record StatusUpdate(@NotNull Delivery.Status status) {
    }

    private final DeliveryService deliveries;

    DeliveryController(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @GetMapping("/api/deliveries")
    Flux<Delivery> list() {
        return deliveries.findAll();
    }

    @GetMapping("/api/deliveries/{id}")
    Mono<Delivery> get(@PathVariable long id) {
        return deliveries.find(id);
    }

    @GetMapping("/internal/deliveries/by-order/{id}")
    Mono<Delivery> byOrder(@PathVariable long id,
            @RequestHeader(name = RequestIds.HEADER, required = false) String requestId) {
        return deliveries.findByOrder(id).doOnNext(delivery -> log.info("requestId={} order={} lookup",
                RequestIds.normalize(requestId), id));
    }

    @PutMapping("/api/deliveries/{id}")
    Mono<Delivery> update(@PathVariable long id, @Valid @RequestBody StatusUpdate request) {
        return deliveries.update(id, request.status());
    }

    @GetMapping(path = "/api/deliveries/{id}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    Mono<ResponseEntity<Flux<ServerSentEvent<DeliveryEvent>>>> stream(@PathVariable long id) {
        return deliveries.find(id).map(delivery -> ResponseEntity.ok()
                .contentType(MediaType.TEXT_EVENT_STREAM)
                .body(deliveries.events(id).map(event -> ServerSentEvent.builder(event)
                        .id(Integer.toString(event.version()))
                        .event("delivery-status")
                        .build())));
    }
}
