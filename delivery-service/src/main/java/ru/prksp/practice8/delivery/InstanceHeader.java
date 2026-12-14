package ru.prksp.practice8.delivery;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

@Component
class InstanceHeader implements WebFilter {
    private final String instance;

    InstanceHeader(@Value("${eureka.instance.instance-id}") String instance) {
        this.instance = instance;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        exchange.getResponse().getHeaders().set("X-Service-Instance", instance);
        return chain.filter(exchange);
    }
}
