package com.whatsappbusinessos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * WhatsApp Business OS — SaaS Platform for Nigerian SMEs.
 *
 * <p>Modular Monolith with Event-Driven Internals architecture.
 * Clean package-by-module separation enabling progressive microservice extraction in Phase 3.
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
@ConfigurationPropertiesScan
public class WhatsAppBusinessOsApplication {

    public static void main(String[] args) {
        SpringApplication.run(WhatsAppBusinessOsApplication.class, args);
    }
}
