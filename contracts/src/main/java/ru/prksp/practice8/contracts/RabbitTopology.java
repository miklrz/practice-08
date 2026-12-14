package ru.prksp.practice8.contracts;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;

public final class RabbitTopology {
    private RabbitTopology() {
    }

    public static Declarables orderCreated() {
        String deadLetterQueue = OrderCreated.DELIVERY_QUEUE + ".dead";
        DirectExchange exchange = new DirectExchange(OrderCreated.EXCHANGE);
        Queue queue = QueueBuilder.durable(OrderCreated.DELIVERY_QUEUE)
                .deadLetterExchange("").deadLetterRoutingKey(deadLetterQueue).build();
        return new Declarables(exchange, queue, QueueBuilder.durable(deadLetterQueue).build(),
                BindingBuilder.bind(queue).to(exchange).with(OrderCreated.ROUTING_KEY));
    }
}
