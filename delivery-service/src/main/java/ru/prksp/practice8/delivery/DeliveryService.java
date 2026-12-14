package ru.prksp.practice8.delivery;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ru.prksp.practice8.contracts.OrderCreated;

@Service
class DeliveryService {
    private final DeliveryRepository repository;
    private final TransactionalOperator transactions;
    private final Duration pollInterval;

    DeliveryService(DeliveryRepository repository, TransactionalOperator transactions,
                    @Value("${delivery.events.poll-interval}") Duration pollInterval) {
        this.repository = repository;
        this.transactions = transactions;
        this.pollInterval = pollInterval;
    }

    Flux<Delivery> findAll() {
        return repository.findAll();
    }

    Mono<Delivery> find(long id) {
        return repository.find(id)
                .switchIfEmpty(Mono.error(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Delivery not found")));
    }

    Mono<Delivery> findByOrder(long orderId) {
        return repository.findByOrder(orderId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Delivery not found")));
    }

    Mono<Boolean> create(OrderCreated event) {
        return transactions.transactional(repository.insert(event)
                .flatMap(delivery -> repository.insertEvent(delivery).thenReturn(true))
                .defaultIfEmpty(false));
    }

    Mono<Delivery> update(long id, Delivery.Status next) {
        return transactions.transactional(find(id).flatMap(current -> {
            if (current.status() == next) {
                return Mono.just(current);
            }
            if (!current.status().canAdvanceTo(next)) {
                return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,
                        "Invalid transition from " + current.status() + " to " + next));
            }
            return saveStatus(current.withStatus(next));
        }));
    }

    Flux<DeliveryEvent> events(long id) {
        // A subscriber reads one version at a time. An absent version is retried until it is committed.
        return Flux.range(1, Integer.MAX_VALUE)
                .concatMap(version -> Mono.defer(() -> repository.findEvent(id, version))
                        .repeatWhenEmpty(empty -> empty.delayElements(pollInterval)), 0)
                .takeUntil(event -> event.status().endsStream());
    }

    private Mono<Delivery> saveStatus(Delivery updated) {
        return repository.updateStatus(updated)
                .filter(rows -> rows == 1)
                .switchIfEmpty(Mono.error(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Delivery changed concurrently, retry with its current status")))
                .flatMap(rows -> repository.insertEvent(updated).thenReturn(updated));
    }
}
