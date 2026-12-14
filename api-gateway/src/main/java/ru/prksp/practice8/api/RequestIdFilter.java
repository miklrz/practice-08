package ru.prksp.practice8.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import ru.prksp.practice8.contracts.RequestIds;

@Component
class RequestIdFilter implements GlobalFilter, Ordered {
    private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String requestId = RequestIds.normalize(exchange.getRequest().getHeaders().getFirst(RequestIds.HEADER));
        exchange.getResponse().getHeaders().set(RequestIds.HEADER, requestId);
        log.info("requestId={} method={} path={}", requestId, exchange.getRequest().getMethod(),
                exchange.getRequest().getPath().value());
        return chain.filter(exchange.mutate().request(request -> request
                .headers(headers -> headers.set(RequestIds.HEADER, requestId))).build());
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
