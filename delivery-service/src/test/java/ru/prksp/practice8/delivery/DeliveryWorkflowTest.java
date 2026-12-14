package ru.prksp.practice8.delivery;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import ru.prksp.practice8.contracts.OrderCreated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DeliveryWorkflowTest {
    private final DeliveryRepository repository = mock(DeliveryRepository.class);
    private final TransactionalOperator transactions = mock(TransactionalOperator.class);
    private final DeliveryService service = new DeliveryService(repository, transactions, Duration.ofMillis(20));

    DeliveryWorkflowTest() {
        when(transactions.transactional(any(Mono.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void duplicateDoesNotAppendAnInitialStatus() {
        var event = new OrderCreated(UUID.randomUUID(), 1, "адрес");
        when(repository.insert(event)).thenReturn(Mono.empty());

        StepVerifier.create(service.create(event)).expectNext(false).verifyComplete();

        verify(repository, never()).insertEvent(any(Delivery.class));
    }

    @Test
    void rejectsSkippingAnIntermediateStatus() {
        when(repository.find(1L)).thenReturn(Mono.just(new Delivery(1, 1, "адрес", Delivery.Status.CREATED, 1)));

        StepVerifier.create(service.update(1, Delivery.Status.DELIVERED))
                .expectErrorSatisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value())
                        .isEqualTo(409)).verify();

        verify(repository, never()).updateStatus(any(Delivery.class));
    }
}
