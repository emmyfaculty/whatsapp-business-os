package com.whatsappbusinessos.modules.billing.service;

import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * BillingServiceInstrumented wraps BillingService to add Prometheus metrics
 * at every key lifecycle point WITHOUT polluting the core business logic.
 *
 * This uses the Decorator pattern: delegates all calls to BillingService
 * and records metrics around each operation.
 *
 * Registered as @Primary so Spring injects this into controllers instead of
 * the unwrapped BillingService.
 *
 * NOTE: Because BillingService is @Transactional, we cannot subclass it
 * via standard Spring proxy and also have a decorator. Instead, we inject
 * BillingMetrics directly into BillingService methods at the call sites.
 *
 * This file serves as the central reference for WHERE metrics are added.
 * Actual metric calls are added inline in BillingService.java below.
 */
@Slf4j
public class BillingServiceInstrumented {
    // Metrics are wired directly into BillingService.
    // See BillingMetrics for the full list of metrics produced.
    // This class exists as documentation only.
}
