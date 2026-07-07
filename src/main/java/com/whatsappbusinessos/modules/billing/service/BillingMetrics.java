package com.whatsappbusinessos.modules.billing.service;

import com.whatsappbusinessos.modules.billing.entity.PaymentTransaction;
import com.whatsappbusinessos.modules.billing.entity.Subscription;
import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * BillingMetrics — Prometheus/Micrometer instrumentation for billing events.
 *
 * Metrics exposed (all prefixed with "wbos.billing."):
 *
 *   wbos.billing.subscription.activated   (counter, tags: plan, provider)
 *   wbos.billing.subscription.cancelled   (counter, tags: plan, provider)
 *   wbos.billing.payment.success          (counter, tags: plan, provider, amount_bucket)
 *   wbos.billing.payment.failed           (counter, tags: plan, provider)
 *   wbos.billing.payment.refund           (counter, tags: provider)
 *   wbos.billing.grace_period.started     (counter)
 *   wbos.billing.trial.expired            (counter)
 *   wbos.billing.checkout.initiated       (counter, tags: plan, provider)
 *   wbos.billing.webhook.received         (counter, tags: provider, event)
 *   wbos.billing.webhook.rejected         (counter, tags: provider, reason)
 *
 * Available on: /actuator/prometheus  →  scrape into Prometheus → Grafana
 */
@Slf4j
@Component
public class BillingMetrics {

    private final MeterRegistry registry;

    public BillingMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    // ── Subscription lifecycle ────────────────────────────────

    public void recordSubscriptionActivated(Organisation.SubscriptionPlan plan,
                                             Subscription.PaymentProvider provider) {
        Counter.builder("wbos.billing.subscription.activated")
                .description("Number of subscriptions activated")
                .tag("plan", plan.name())
                .tag("provider", provider != null ? provider.name() : "UNKNOWN")
                .register(registry)
                .increment();

        log.debug("[Metrics] subscription.activated plan={}, provider={}", plan, provider);
    }

    public void recordSubscriptionCancelled(Organisation.SubscriptionPlan plan,
                                             Subscription.PaymentProvider provider) {
        Counter.builder("wbos.billing.subscription.cancelled")
                .description("Number of subscriptions cancelled")
                .tag("plan", plan.name())
                .tag("provider", provider != null ? provider.name() : "UNKNOWN")
                .register(registry)
                .increment();
    }

    public void recordTrialExpired() {
        Counter.builder("wbos.billing.trial.expired")
                .description("Number of trial subscriptions that expired without converting")
                .register(registry)
                .increment();
    }

    public void recordGracePeriodStarted() {
        Counter.builder("wbos.billing.grace_period.started")
                .description("Number of subscriptions that entered the grace period")
                .register(registry)
                .increment();
    }

    // ── Payment events ────────────────────────────────────────

    public void recordPaymentSuccess(Organisation.SubscriptionPlan plan,
                                      Subscription.PaymentProvider provider,
                                      long amountNgn) {
        String amountBucket = amountBucket(amountNgn);

        Counter.builder("wbos.billing.payment.success")
                .description("Successful payment transactions")
                .tag("plan", plan.name())
                .tag("provider", provider.name())
                .tag("amount_bucket", amountBucket)
                .register(registry)
                .increment();

        log.info("[Metrics] payment.success plan={}, provider={}, amount=₦{}",
                plan, provider, amountNgn);
    }

    public void recordPaymentFailed(Organisation.SubscriptionPlan plan,
                                     Subscription.PaymentProvider provider) {
        Counter.builder("wbos.billing.payment.failed")
                .description("Failed payment transactions")
                .tag("plan", plan != null ? plan.name() : "UNKNOWN")
                .tag("provider", provider.name())
                .register(registry)
                .increment();

        log.warn("[Metrics] payment.failed plan={}, provider={}", plan, provider);
    }

    public void recordRefund(Subscription.PaymentProvider provider) {
        Counter.builder("wbos.billing.payment.refund")
                .description("Refund transactions processed")
                .tag("provider", provider.name())
                .register(registry)
                .increment();
    }

    // ── Checkout ──────────────────────────────────────────────

    public void recordCheckoutInitiated(Organisation.SubscriptionPlan plan,
                                         Subscription.PaymentProvider provider) {
        Counter.builder("wbos.billing.checkout.initiated")
                .description("Checkout sessions initiated (customer redirected to payment page)")
                .tag("plan", plan.name())
                .tag("provider", provider.name())
                .register(registry)
                .increment();
    }

    // ── Webhook events ────────────────────────────────────────

    public void recordWebhookReceived(Subscription.PaymentProvider provider, String event) {
        Counter.builder("wbos.billing.webhook.received")
                .description("Payment webhooks received from providers")
                .tag("provider", provider.name())
                .tag("event", sanitiseEventName(event))
                .register(registry)
                .increment();
    }

    public void recordWebhookRejected(Subscription.PaymentProvider provider, String reason) {
        Counter.builder("wbos.billing.webhook.rejected")
                .description("Payment webhooks rejected (invalid signature)")
                .tag("provider", provider.name())
                .tag("reason", reason)
                .register(registry)
                .increment();

        log.warn("[Metrics] webhook.rejected provider={}, reason={}", provider, reason);
    }

    // ── Checkout latency timer ────────────────────────────────

    /**
     * Times how long checkout initiation takes (Paystack/Flutterwave API call latency).
     */
    public Timer.Sample startCheckoutTimer() {
        return Timer.start(registry);
    }

    public void stopCheckoutTimer(Timer.Sample sample, Organisation.SubscriptionPlan plan,
                                   Subscription.PaymentProvider provider, boolean success) {
        Timer timer = Timer.builder("wbos.billing.checkout.duration")
                .description("Time taken to initiate a checkout session")
                .tag("plan", plan.name())
                .tag("provider", provider.name())
                .tag("success", String.valueOf(success))
                .register(registry);

        sample.stop(timer);
    }

    // ── Helpers ───────────────────────────────────────────────

    private String amountBucket(long amountNgn) {
        if (amountNgn <= 5_000)      return "0-5000";
        if (amountNgn <= 15_000)     return "5001-15000";
        if (amountNgn <= 35_000)     return "15001-35000";
        return "35001+";
    }

    /** Sanitise event names for Prometheus label compliance (no dots, max 64 chars) */
    private String sanitiseEventName(String event) {
        if (event == null) return "unknown";
        return event.replace(".", "_").substring(0, Math.min(event.length(), 64));
    }
}
