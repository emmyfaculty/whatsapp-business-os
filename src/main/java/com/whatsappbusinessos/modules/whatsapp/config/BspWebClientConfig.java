package com.whatsappbusinessos.modules.whatsapp.config;

import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Shared WebClient bean for all BSP HTTP calls.
 *
 * Configuration:
 * - Connect timeout: 5 seconds
 * - Read/write timeout: 30 seconds (Meta can be slow on media uploads)
 * - Logs outgoing requests and error responses at DEBUG level
 * - No default base URL — each BSP client sets its own via .mutate().baseUrl()
 */
@Slf4j
@Configuration
public class BspWebClientConfig {

    @Bean(name = "bspWebClient")
    public WebClient bspWebClient() {
        HttpClient httpClient = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 5_000)
                .responseTimeout(Duration.ofSeconds(30))
                .doOnConnected(conn -> conn
                        .addHandlerLast(new ReadTimeoutHandler(30, TimeUnit.SECONDS))
                        .addHandlerLast(new WriteTimeoutHandler(30, TimeUnit.SECONDS)));

        return WebClient.builder()
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .filter(logRequest())
                .filter(logErrorResponse())
                .build();
    }

    private ExchangeFilterFunction logRequest() {
        return ExchangeFilterFunction.ofRequestProcessor(req -> {
            log.debug("[BSP] --> {} {}", req.method(), req.url());
            return Mono.just(req);
        });
    }

    private ExchangeFilterFunction logErrorResponse() {
        return ExchangeFilterFunction.ofResponseProcessor(res -> {
            if (res.statusCode().isError()) {
                log.warn("[BSP] <-- {} {}", res.statusCode().value(),
                        res.statusCode());
            }
            return Mono.just(res);
        });
    }
}
