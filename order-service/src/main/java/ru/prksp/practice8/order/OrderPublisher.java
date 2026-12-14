package ru.prksp.practice8.order;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.prksp.practice8.contracts.OrderCreated;
import ru.prksp.practice8.contracts.RequestIds;
import ru.prksp.practice8.contracts.RabbitTopology;

@Component
class OrderPublisher {
    private static final Logger log = LoggerFactory.getLogger(OrderPublisher.class);
    private final OrderStore orders;
    private final RabbitTemplate rabbit;

    OrderPublisher(OrderStore orders, RabbitTemplate rabbit) {
        this.orders = orders;
        this.rabbit = rabbit;
    }

    @Scheduled(fixedDelayString = "${outbox.poll-interval:250ms}")
    @Transactional
    public void publishNext() {
        for (OrderStore.Pending pending : orders.pending()) {
            if (publish(pending)) {
                orders.markPublished(pending.event().eventId());
            } else {
                orders.moveToBack(pending.event().eventId());
            }
        }
    }

    private boolean publish(OrderStore.Pending pending) {
        OrderCreated event = pending.event();
        CorrelationData correlation = new CorrelationData();
        try {
            rabbit.convertAndSend(OrderCreated.EXCHANGE, OrderCreated.ROUTING_KEY, event, message -> {
                var properties = message.getMessageProperties();
                properties.setHeader(RequestIds.HEADER, pending.requestId());
                properties.setMessageId(event.eventId().toString());
                properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                return message;
            }, correlation);
            var confirm = correlation.getFuture().get(3, TimeUnit.SECONDS);
            if (confirm.isAck() && correlation.getReturned() == null) {
                log.info("requestId={} event=OrderCreated eventId={} order={} published",
                        pending.requestId(), event.eventId(), event.orderId());
                return true;
            }
            log.warn("eventId={} publisherConfirm={} routed={}", event.eventId(), confirm.isAck(),
                    correlation.getReturned() == null);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (AmqpException | ExecutionException | TimeoutException exception) {
            log.warn("eventId={} publication deferred: {}", event.eventId(), exception.getClass().getSimpleName());
        }
        return false;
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
