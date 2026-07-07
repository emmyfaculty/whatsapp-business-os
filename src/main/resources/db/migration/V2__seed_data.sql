-- ============================================================
-- V2__seed_data.sql
-- WhatsApp Business OS — Seed Data
--
-- Idempotent: uses ON CONFLICT DO NOTHING
-- ============================================================

-- ── Subscription plan feature flags (reference data) ─────────
CREATE TABLE IF NOT EXISTS plan_features (
    plan         VARCHAR(20) NOT NULL,
    feature_key  VARCHAR(100) NOT NULL,
    enabled      BOOLEAN NOT NULL DEFAULT TRUE,
    limit_value  INTEGER,   -- null = unlimited
    PRIMARY KEY (plan, feature_key)
);

INSERT INTO plan_features (plan, feature_key, enabled, limit_value) VALUES
    -- STARTER
    ('STARTER', 'shared_inbox',       true,  NULL),
    ('STARTER', 'basic_crm',          true,  NULL),
    ('STARTER', 'basic_automation',   true,  NULL),
    ('STARTER', 'analytics_basic',    true,  NULL),
    ('STARTER', 'max_agents',         true,  2),
    ('STARTER', 'max_wa_numbers',     true,  1),
    ('STARTER', 'monthly_messages',   true,  1000),
    ('STARTER', 'broadcast',          false, NULL),
    ('STARTER', 'api_access',         false, NULL),
    -- GROWTH
    ('GROWTH',  'shared_inbox',       true,  NULL),
    ('GROWTH',  'basic_crm',          true,  NULL),
    ('GROWTH',  'advanced_crm',       true,  NULL),
    ('GROWTH',  'basic_automation',   true,  NULL),
    ('GROWTH',  'analytics_basic',    true,  NULL),
    ('GROWTH',  'analytics_advanced', true,  NULL),
    ('GROWTH',  'broadcast',          true,  5000),
    ('GROWTH',  'max_agents',         true,  8),
    ('GROWTH',  'max_wa_numbers',     true,  3),
    ('GROWTH',  'monthly_messages',   true,  50000),
    ('GROWTH',  'api_access',         false, NULL),
    -- BUSINESS
    ('BUSINESS','shared_inbox',       true,  NULL),
    ('BUSINESS','advanced_crm',       true,  NULL),
    ('BUSINESS','advanced_automation',true,  NULL),
    ('BUSINESS','analytics_advanced', true,  NULL),
    ('BUSINESS','broadcast',          true,  NULL),
    ('BUSINESS','api_access',         true,  NULL),
    ('BUSINESS','max_agents',         true,  25),
    ('BUSINESS','max_wa_numbers',     true,  10),
    ('BUSINESS','monthly_messages',   true,  500000),
    -- ENTERPRISE
    ('ENTERPRISE','shared_inbox',     true,  NULL),
    ('ENTERPRISE','advanced_crm',     true,  NULL),
    ('ENTERPRISE','advanced_automation',true,NULL),
    ('ENTERPRISE','analytics_advanced',true, NULL),
    ('ENTERPRISE','broadcast',        true,  NULL),
    ('ENTERPRISE','api_access',       true,  NULL),
    ('ENTERPRISE','white_label',      true,  NULL),
    ('ENTERPRISE','max_agents',       true,  NULL),
    ('ENTERPRISE','max_wa_numbers',   true,  NULL),
    ('ENTERPRISE','monthly_messages', true,  NULL)
ON CONFLICT (plan, feature_key) DO NOTHING;
