-- ============================================================
-- V3__billing_schema.sql
-- WhatsApp Business OS — Billing & Payment Tables
-- ============================================================

-- ── Add provider columns to subscriptions ────────────────────
ALTER TABLE subscriptions
    ADD COLUMN IF NOT EXISTS active_provider            VARCHAR(20),
    ADD COLUMN IF NOT EXISTS paystack_subscription_code VARCHAR(100),
    ADD COLUMN IF NOT EXISTS paystack_email_token       VARCHAR(100),
    ADD COLUMN IF NOT EXISTS paystack_plan_code         VARCHAR(50),
    ADD COLUMN IF NOT EXISTS paystack_authorization_code VARCHAR(100),
    ADD COLUMN IF NOT EXISTS flutterwave_subscription_id VARCHAR(100),
    ADD COLUMN IF NOT EXISTS flutterwave_customer_id    VARCHAR(100),
    ADD COLUMN IF NOT EXISTS flutterwave_tx_ref         VARCHAR(150);

-- ── Indexes for webhook subscription lookups ─────────────────
CREATE INDEX IF NOT EXISTS idx_subscriptions_paystack_code
    ON subscriptions(paystack_subscription_code)
    WHERE paystack_subscription_code IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_subscriptions_paystack_customer
    ON subscriptions(paystack_customer_id)
    WHERE paystack_customer_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_subscriptions_flw_sub
    ON subscriptions(flutterwave_subscription_id)
    WHERE flutterwave_subscription_id IS NOT NULL;

-- ── Payment Transactions (append-only ledger) ─────────────────
CREATE TABLE IF NOT EXISTS payment_transactions (
                                                    id                      UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    organisation_id         UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
    provider                VARCHAR(20) NOT NULL,
    provider_reference      VARCHAR(200) NOT NULL UNIQUE,
    provider_transaction_id VARCHAR(200),
    type                    VARCHAR(20) NOT NULL DEFAULT 'CHARGE',
    status                  VARCHAR(20) NOT NULL,
    amount_kobo             BIGINT NOT NULL DEFAULT 0,
    amount_ngn              NUMERIC(12, 2) NOT NULL DEFAULT 0,
    currency                VARCHAR(3) NOT NULL DEFAULT 'NGN',
    plan                    VARCHAR(20),
    invoice_number          VARCHAR(50),
    failure_reason          VARCHAR(500),
    provider_payload        TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );

CREATE INDEX IF NOT EXISTS idx_payment_tx_org
    ON payment_transactions(organisation_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_payment_tx_ref
    ON payment_transactions(provider_reference);

CREATE INDEX IF NOT EXISTS idx_payment_tx_provider
    ON payment_transactions(provider, status);

-- ── Trigger for subscriptions.updated_at ─────────────────────
-- CREATE TRIGGER IF NOT EXISTS is NOT valid PostgreSQL syntax.
-- Use a DO block to conditionally create the trigger instead.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_trigger
        WHERE tgname = 'trg_subscriptions_updated_at'
          AND tgrelid = 'subscriptions'::regclass
    ) THEN
CREATE TRIGGER trg_subscriptions_updated_at
    BEFORE UPDATE ON subscriptions
    FOR EACH ROW EXECUTE FUNCTION update_updated_at();
END IF;
END;
$$;

-- ── Seed: give existing orgs a trial subscription if missing ──
INSERT INTO subscriptions (
    id,
    organisation_id,
    plan,
    status,
    trial_ends_at,
    created_at,
    updated_at
)
SELECT
    uuid_generate_v4(),
    o.id,
    'TRIAL',
    'TRIAL',
    NOW() + INTERVAL '14 days',
    NOW(),
    NOW()
FROM organisations o
WHERE NOT EXISTS (
    SELECT 1 FROM subscriptions s WHERE s.organisation_id = o.id
    );