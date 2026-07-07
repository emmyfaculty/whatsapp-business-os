package com.whatsappbusinessos.modules.billing.entity;

import com.whatsappbusinessos.modules.organisation.entity.Organisation;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * PaymentTransaction — immutable ledger record for every payment event.
 *
 * Created for:
 *   - Successful charges (subscription renewal, one-off)
 *   - Failed charge attempts
 *   - Refunds
 *   - Manual adjustments
 *
 * Records are NEVER updated after creation (append-only, like audit_logs).
 * For Nigerian tax compliance, each record carries the invoice reference
 * and amount in NGN.
 */
@Entity
@Table(
    name = "payment_transactions",
    indexes = {
        @Index(name = "idx_payment_tx_org", columnList = "organisation_id, created_at DESC"),
        @Index(name = "idx_payment_tx_ref", columnList = "provider_reference", unique = true),
    }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PaymentTransaction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "organisation_id", nullable = false, updatable = false)
    private UUID organisationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 20, updatable = false)
    private Subscription.PaymentProvider provider;

    /** Provider's transaction reference (e.g. Paystack reference, Flutterwave tx_ref) */
    @Column(name = "provider_reference", nullable = false, updatable = false, length = 200)
    private String providerReference;

    /** Provider's internal transaction/charge ID */
    @Column(name = "provider_transaction_id", updatable = false, length = 200)
    private String providerTransactionId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 20, updatable = false)
    private TransactionType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransactionStatus status;

    /** Amount in smallest currency unit (kobo for NGN: ₦5,000 = 500000 kobo) */
    @Column(name = "amount_kobo", nullable = false, updatable = false)
    private Long amountKobo;

    /** Convenience: amount in NGN for display/reporting */
    @Column(name = "amount_ngn", nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal amountNgn;

    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    @Builder.Default
    private String currency = "NGN";

    @Enumerated(EnumType.STRING)
    @Column(name = "plan", length = 20, updatable = false)
    private Organisation.SubscriptionPlan plan;

    /** Invoice number for FIRS tax compliance */
    @Column(name = "invoice_number", length = 50)
    private String invoiceNumber;

    /** Failure reason from provider */
    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    /** Raw provider webhook payload (JSON) for auditability */
    @Column(name = "provider_payload", columnDefinition = "TEXT", updatable = false)
    private String providerPayload;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    // ── Helpers ───────────────────────────────────────────────

    public static BigDecimal kobotoNgn(Long kobo) {
        if (kobo == null) return BigDecimal.ZERO;
        return BigDecimal.valueOf(kobo).divide(BigDecimal.valueOf(100));
    }

    public static Long ngnToKobo(BigDecimal ngn) {
        if (ngn == null) return 0L;
        return ngn.multiply(BigDecimal.valueOf(100)).longValue();
    }

    public enum TransactionType {
        CHARGE,        // Subscription renewal or first payment
        REFUND,        // Full or partial refund
        ADJUSTMENT     // Manual credit / debit
    }

    public enum TransactionStatus {
        SUCCESS,
        FAILED,
        PENDING,
        ABANDONED,     // Customer abandoned checkout
        REVERSED       // Refunded / charged back
    }
}
