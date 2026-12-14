package ru.prksp.practice8.delivery;

import java.time.Duration;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;
import ru.prksp.practice8.contracts.OrderCreated;
import ru.prksp.practice8.contracts.RequestIds;
import ru.prksp.practice8.contracts.RabbitTopology;

@Component
class OrderListener {
    private static final Logger log = LoggerFactory.getLogger(OrderListener.class);

    private final DeliveryService deliveries;

    OrderListener(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    @RabbitListener(queues = OrderCreated.DELIVERY_QUEUE)
    Mono<Void> consume(OrderCreated event, @Header(name = RequestIds.HEADER, required = false) String requestId) {
        return Mono.defer(() -> deliveries.create(event))
                .retryWhen(Retry.backoff(2, Duration.ofMillis(200))
                        .maxBackoff(Duration.ofSeconds(1)).filter(TransientDataAccessException.class::isInstance))
                .doOnNext(created -> log.info("requestId={} event=OrderCreated eventId={} order={} delivery={}",
                        RequestIds.normalize(requestId), event.eventId(), event.orderId(), created ? "created" : "duplicate"))
                .then();
    }

    @Configuration(proxyBeanMethods = false)
    static class Messaging {
        @Bean
        Jackson2JsonMessageConverter jsonMessageConverter(ObjectMapper json) {
            return new Jackson2JsonMessageConverter(json);
        }

        @Bean
        Declarables orderCreatedTopology() {
            return RabbitTopology.orderCreated();
        }
    }
}
