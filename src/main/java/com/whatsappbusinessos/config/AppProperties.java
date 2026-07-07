package com.whatsappbusinessos.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Type-safe binding of app.* properties from application.yml.
 * Validated at startup — misconfiguration fails fast.
 */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private RateLimit rateLimit = new RateLimit();
    private WhatsApp whatsapp = new WhatsApp();
    private Billing billing = new Billing();
    private Sla sla = new Sla();
    private Cors cors = new Cors();
    private Mail mail = new Mail();
    private Features features = new Features();

    @Getter @Setter
    public static class Jwt {
        private String secret;
        private long accessTokenExpiryMs = 900_000L;
        private long refreshTokenExpiryMs = 604_800_000L;
    }

    @Getter @Setter
    public static class RateLimit {
        private int authenticatedRpm = 1000;
        private int unauthenticatedRpm = 100;
    }

    @Getter @Setter
    public static class WhatsApp {
        private String bspProvider = "mock";
        private String apiBaseUrl;
        private String apiKey;
        private String webhookVerifyToken;
        private String webhookSecret;
        private long maxMediaSizeBytes = 20_971_520L;
    }

    @Getter @Setter
    public static class Billing {
        private String paystackSecretKey;
        private String paystackPublicKey;
        private String flutterwaveSecretKey;
        private String callbackBaseUrl = "https://app.whatsappbusinessos.com";
        private int gracePeriodDays = 7;
        private int trialPeriodDays = 14;
    }

    @Getter @Setter
    public static class Sla {
        private int defaultFirstResponseMinutes = 60;
        private int defaultResolutionMinutes = 1440;
    }

    @Getter @Setter
    public static class Cors {
        private List<String> allowedOrigins = List.of("http://localhost:3000");
    }

    @Getter @Setter
    public static class Mail {
        private String fromAddress = "noreply@whatsappbusinessos.com";
        private String fromName = "WhatsApp Business OS";
    }

    @Getter @Setter
    public static class Features {
        private boolean twoFactorAuthEnabled = true;
        private boolean aiReplyAssistantEnabled = false;
    }
}
