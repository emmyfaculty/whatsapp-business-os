package com.whatsappbusinessos.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * RabbitMQ topology and async executor configuration.
 *
 * Queues:
 *   wbos.webhooks       — inbound WhatsApp webhook events (high priority)
 *   wbos.notifications  — email and in-app notifications
 *   wbos.broadcasts     — broadcast message delivery batches
 *   wbos.dlq            — dead-letter queue for all failed messages
 *
 * All queues are durable (survive broker restart).
 * Failed messages (after max retries) route to the DLQ for inspection.
 */
@Configuration
public class MessagingConfig {

    // ── Queue names ───────────────────────────────────────────

    public static final String WEBHOOK_QUEUE        = "wbos.webhooks";
    public static final String NOTIFICATION_QUEUE   = "wbos.notifications";
    public static final String BROADCAST_QUEUE      = "wbos.broadcasts";
    public static final String DEAD_LETTER_QUEUE    = "wbos.dlq";

    public static final String WBOS_EXCHANGE        = "wbos.exchange";
    public static final String DLX_EXCHANGE         = "wbos.dlx";

    // ── Exchange ──────────────────────────────────────────────

    @Bean
    public DirectExchange wbosExchange() {
        return ExchangeBuilder.directExchange(WBOS_EXCHANGE)
                .durable(true)
                .build();
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder.directExchange(DLX_EXCHANGE)
                .durable(true)
                .build();
    }

    // ── Queues ────────────────────────────────────────────────

    @Bean
    public Queue webhookQueue() {
        return QueueBuilder.durable(WEBHOOK_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", "dlq")
                .withArgument("x-message-ttl", 300_000)   // 5 min max age
                .build();
    }

    @Bean
    public Queue notificationQueue() {
        return QueueBuilder.durable(NOTIFICATION_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", "dlq")
                .build();
    }

    @Bean
    public Queue broadcastQueue() {
        return QueueBuilder.durable(BROADCAST_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", "dlq")
                .build();
    }

    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(DEAD_LETTER_QUEUE).build();
    }

    // ── Bindings ──────────────────────────────────────────────

    @Bean public Binding webhookBinding()      { return BindingBuilder.bind(webhookQueue()).to(wbosExchange()).with("webhook"); }
    @Bean public Binding notificationBinding() { return BindingBuilder.bind(notificationQueue()).to(wbosExchange()).with("notification"); }
    @Bean public Binding broadcastBinding()    { return BindingBuilder.bind(broadcastQueue()).to(wbosExchange()).with("broadcast"); }
    @Bean public Binding dlqBinding()          { return BindingBuilder.bind(deadLetterQueue()).to(deadLetterExchange()).with("dlq"); }

    // ── Message converter ─────────────────────────────────────

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter());
        return template;
    }

    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jsonMessageConverter());
        factory.setDefaultRequeueRejected(false); // Don't requeue; let DLQ handle it
        return factory;
    }

    // ── Async executor for @Async broadcast delivery ──────────

    @Bean(name = "broadcastExecutor")
    public Executor broadcastExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("broadcast-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }

    // ── General async executor for @Async methods ─────────────

    @Bean(name = "taskExecutor")
    public Executor taskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("wbos-async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
