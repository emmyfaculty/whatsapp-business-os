-- ============================================================
-- V1__baseline_schema.sql
-- WhatsApp Business OS — Initial Database Schema
--
-- Multi-tenancy: Row-Level Security (RLS) via organisation_id
-- All tables inherit the tenant isolation pattern.
-- ============================================================

-- ── EXTENSIONS ────────────────────────────────────────────────
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "pg_trgm";    -- For full-text trigram search
CREATE EXTENSION IF NOT EXISTS "unaccent";   -- For accent-insensitive search

-- ============================================================
-- ORGANISATIONS (tenant root — no organisation_id FK)
-- ============================================================
CREATE TABLE organisations (
                               id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                               organisation_id     UUID NOT NULL,                -- Self-referential; set to own id
                               name                VARCHAR(200) NOT NULL,
                               slug                VARCHAR(220) NOT NULL UNIQUE,
                               industry            VARCHAR(100),
                               timezone            VARCHAR(50) NOT NULL DEFAULT 'Africa/Lagos',
                               logo_url            TEXT,
                               subscription_plan   VARCHAR(20) NOT NULL DEFAULT 'TRIAL',
                               subscription_status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
                               whatsapp_numbers    TEXT[] DEFAULT '{}',
                               settings            JSONB NOT NULL DEFAULT '{}',
                               trial_ends_at       TIMESTAMPTZ,
                               created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                               updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                               created_by          UUID,
                               updated_by          UUID
);

CREATE INDEX idx_organisations_slug ON organisations(slug);
CREATE INDEX idx_organisations_plan ON organisations(subscription_plan, subscription_status);

-- ============================================================
-- USERS
-- ============================================================
CREATE TABLE users (
                       id                              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                       organisation_id                 UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                       email                           VARCHAR(255) NOT NULL UNIQUE,
                       password_hash                   TEXT NOT NULL,
                       first_name                      VARCHAR(100) NOT NULL,
                       last_name                       VARCHAR(100) NOT NULL,
                       avatar_url                      TEXT,
                       role                            VARCHAR(20) NOT NULL DEFAULT 'AGENT',
                       is_active                       BOOLEAN NOT NULL DEFAULT TRUE,
                       email_verified                  BOOLEAN NOT NULL DEFAULT FALSE,
                       email_verification_token        VARCHAR(128),
                       email_verification_token_expiry TIMESTAMPTZ,
                       password_reset_token            TEXT,
                       password_reset_token_expiry     TIMESTAMPTZ,
                       failed_login_attempts           INTEGER NOT NULL DEFAULT 0,
                       locked_until                    TIMESTAMPTZ,
                       last_login_at                   TIMESTAMPTZ,
                       working_hours_start             VARCHAR(5),          -- "09:00"
                       working_hours_end               VARCHAR(5),          -- "17:00"
                       created_at                      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                       updated_at                      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                       created_by                      UUID,
                       updated_by                      UUID
);

CREATE INDEX idx_users_org_id ON users(organisation_id);
CREATE INDEX idx_users_role ON users(organisation_id, role);
CREATE INDEX idx_users_active ON users(organisation_id, is_active);

-- ============================================================
-- REFRESH TOKENS
-- ============================================================
CREATE TABLE refresh_tokens (
                                id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                                token       VARCHAR(512) NOT NULL UNIQUE,
                                user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                                expires_at  TIMESTAMPTZ NOT NULL,
                                revoked     BOOLEAN NOT NULL DEFAULT FALSE,
                                device_info TEXT,
                                ip_address  VARCHAR(45),
                                created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);
CREATE INDEX idx_refresh_tokens_token ON refresh_tokens(token);

-- ============================================================
-- CUSTOMERS (CRM)
-- ============================================================
CREATE TABLE customers (
                           id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                           organisation_id     UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                           phone_number        VARCHAR(20) NOT NULL,
                           full_name           VARCHAR(200),
                           email               VARCHAR(255),
                           location            VARCHAR(200),
                           labels              TEXT[] DEFAULT '{}',
                           custom_fields       JSONB NOT NULL DEFAULT '{}',
                           last_interaction_at TIMESTAMPTZ,
                           opt_out             BOOLEAN NOT NULL DEFAULT FALSE,
                           engagement_score    INTEGER NOT NULL DEFAULT 0,
                           wa_profile_name     VARCHAR(200),
                           created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                           updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                           created_by          UUID,
                           updated_by          UUID,
                           UNIQUE(organisation_id, phone_number)
);

CREATE INDEX idx_customers_org_phone ON customers(organisation_id, phone_number);
CREATE INDEX idx_customers_labels ON customers USING GIN(labels);
CREATE INDEX idx_customers_custom_fields ON customers USING GIN(custom_fields);
CREATE INDEX idx_customers_last_interaction ON customers(organisation_id, last_interaction_at DESC);

-- ============================================================
-- CONVERSATIONS
-- ============================================================
CREATE TYPE conversation_status AS ENUM ('OPEN', 'PENDING', 'IN_PROGRESS', 'RESOLVED', 'CLOSED');
CREATE TYPE conversation_channel AS ENUM ('WHATSAPP', 'INSTAGRAM_DM', 'TELEGRAM');

CREATE TABLE conversations (
                               id                   UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                               organisation_id      UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                               customer_id          UUID NOT NULL REFERENCES customers(id) ON DELETE RESTRICT,
                               assigned_agent_id    UUID REFERENCES users(id) ON DELETE SET NULL,
                               whatsapp_number_id   VARCHAR(50) NOT NULL,
                               status               conversation_status NOT NULL DEFAULT 'OPEN',
                               channel              conversation_channel NOT NULL DEFAULT 'WHATSAPP',
                               tags                 TEXT[] DEFAULT '{}',
                               subject              VARCHAR(255),
                               last_message_at      TIMESTAMPTZ,
                               last_message_preview VARCHAR(255),
                               sla_breach_at        TIMESTAMPTZ,
                               first_response_at    TIMESTAMPTZ,
                               resolved_at          TIMESTAMPTZ,
                               unread_count         INTEGER NOT NULL DEFAULT 0,
                               created_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                               updated_at           TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                               created_by           UUID,
                               updated_by           UUID
);

CREATE INDEX idx_conversations_org_status ON conversations(organisation_id, status);
CREATE INDEX idx_conversations_org_agent ON conversations(organisation_id, assigned_agent_id);
CREATE INDEX idx_conversations_customer ON conversations(customer_id);
CREATE INDEX idx_conversations_last_msg ON conversations(organisation_id, last_message_at DESC);
CREATE INDEX idx_conversations_tags ON conversations USING GIN(tags);

-- ============================================================
-- MESSAGES
-- ============================================================
CREATE TYPE message_direction AS ENUM ('INBOUND', 'OUTBOUND');
CREATE TYPE message_type AS ENUM (
    'TEXT', 'IMAGE', 'VIDEO', 'DOCUMENT', 'AUDIO', 'STICKER',
    'INTERACTIVE_LIST', 'INTERACTIVE_BUTTON', 'TEMPLATE', 'SYSTEM_NOTE'
);
CREATE TYPE delivery_status AS ENUM ('PENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED');

CREATE TABLE messages (
                          id                      UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                          organisation_id         UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                          conversation_id         UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
                          direction               message_direction NOT NULL,
                          content                 TEXT,
                          media_url               TEXT,
                          media_type              VARCHAR(20),
                          media_filename          VARCHAR(255),
                          message_type            message_type NOT NULL DEFAULT 'TEXT',
                          wa_message_id           VARCHAR(256) UNIQUE,
                          delivery_status         delivery_status NOT NULL DEFAULT 'PENDING',
                          sent_by_agent_id        UUID REFERENCES users(id) ON DELETE SET NULL,
                          is_automated            BOOLEAN NOT NULL DEFAULT FALSE,
                          reply_to_wa_message_id  VARCHAR(256),
                          created_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                          updated_at              TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                          created_by              UUID,
                          updated_by              UUID
);

CREATE INDEX idx_messages_conversation ON messages(conversation_id, created_at DESC);
CREATE INDEX idx_messages_org_search ON messages(organisation_id, created_at DESC);
-- Full-text search index on message content
CREATE INDEX idx_messages_fts ON messages USING GIN(to_tsvector('english', COALESCE(content, '')));

-- ============================================================
-- CONVERSATION NOTES (internal — never sent to customer)
-- ============================================================
CREATE TABLE conversation_notes (
                                    id                  UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                                    organisation_id     UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                                    conversation_id     UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
                                    agent_id            UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
                                    content             TEXT NOT NULL,
                                    mentioned_agents    UUID[] DEFAULT '{}',
                                    created_at          TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                    updated_at          TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_notes_conversation ON conversation_notes(conversation_id);

-- ============================================================
-- AUTOMATION RULES
-- ============================================================
CREATE TABLE automation_rules (
                                  id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                                  organisation_id UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                                  name            VARCHAR(200) NOT NULL,
                                  description     TEXT,
                                  trigger_type    VARCHAR(50) NOT NULL,   -- FIRST_MESSAGE, KEYWORD, AWAY_HOURS, FOLLOW_UP_TIMER
                                  trigger_config  JSONB NOT NULL DEFAULT '{}',
                                  action_type     VARCHAR(50) NOT NULL,   -- SEND_MESSAGE, ASSIGN_AGENT, ADD_TAG, CLOSE_CONVERSATION
                                  action_config   JSONB NOT NULL DEFAULT '{}',
                                  priority        INTEGER NOT NULL DEFAULT 100,
                                  is_active       BOOLEAN NOT NULL DEFAULT TRUE,
                                  created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                  updated_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                  created_by      UUID,
                                  updated_by      UUID
);

CREATE INDEX idx_automation_org_active ON automation_rules(organisation_id, is_active, priority);

-- ============================================================
-- BROADCAST CAMPAIGNS
-- ============================================================
CREATE TYPE campaign_status AS ENUM ('DRAFT', 'SCHEDULED', 'SENDING', 'PAUSED', 'COMPLETED', 'CANCELLED', 'FAILED');

CREATE TABLE broadcast_campaigns (
                                     id               UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                                     organisation_id  UUID NOT NULL REFERENCES organisations(id) ON DELETE CASCADE,
                                     name             VARCHAR(200) NOT NULL,
                                     template_name    VARCHAR(200),
                                     template_id      VARCHAR(200),
                                     audience_filter  JSONB NOT NULL DEFAULT '{}',
                                     message_body     TEXT,
                                     scheduled_at     TIMESTAMPTZ,
                                     started_at       TIMESTAMPTZ,
                                     completed_at     TIMESTAMPTZ,
                                     status           campaign_status NOT NULL DEFAULT 'DRAFT',
                                     total_recipients INTEGER NOT NULL DEFAULT 0,
                                     sent_count       INTEGER NOT NULL DEFAULT 0,
                                     delivered_count  INTEGER NOT NULL DEFAULT 0,
                                     read_count       INTEGER NOT NULL DEFAULT 0,
                                     failed_count     INTEGER NOT NULL DEFAULT 0,
                                     created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                     updated_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                     created_by       UUID,
                                     updated_by       UUID
);

CREATE INDEX idx_campaigns_org_status ON broadcast_campaigns(organisation_id, status);

-- ============================================================
-- SUBSCRIPTIONS
-- ============================================================
CREATE TABLE subscriptions (
                               id                        UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                               organisation_id           UUID NOT NULL UNIQUE REFERENCES organisations(id) ON DELETE CASCADE,
                               plan                      VARCHAR(20) NOT NULL DEFAULT 'TRIAL',
                               status                    VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
                               current_period_start      TIMESTAMPTZ,
                               current_period_end        TIMESTAMPTZ,
                               trial_ends_at             TIMESTAMPTZ,
                               grace_period_ends_at      TIMESTAMPTZ,
                               paystack_customer_id      VARCHAR(100),
                               paystack_subscription_id  VARCHAR(100),
                               flutterwave_plan_id       VARCHAR(100),
                               created_at                TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                               updated_at                TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ============================================================
-- AUDIT LOGS (append-only — no updates or deletes)
-- ============================================================
CREATE TABLE audit_logs (
                            id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
                            organisation_id UUID,                           -- Null for system-level actions
                            user_id         UUID,
                            action          VARCHAR(100) NOT NULL,           -- e.g. "conversation.assigned", "user.created"
                            resource_type   VARCHAR(50),                     -- e.g. "Conversation", "User"
                            resource_id     UUID,
                            old_value       JSONB,
                            new_value       JSONB,
                            ip_address      VARCHAR(45),
                            user_agent      TEXT,
                            created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
    -- NO updated_at — audit logs are immutable
);

CREATE INDEX idx_audit_org_created ON audit_logs(organisation_id, created_at DESC);
CREATE INDEX idx_audit_resource ON audit_logs(resource_type, resource_id);
CREATE INDEX idx_audit_user ON audit_logs(user_id, created_at DESC);

-- ============================================================
-- ROW-LEVEL SECURITY POLICIES
-- (Application sets app.current_organisation_id at connection time)
-- ============================================================

ALTER TABLE users ENABLE ROW LEVEL SECURITY;
ALTER TABLE customers ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversations ENABLE ROW LEVEL SECURITY;
ALTER TABLE messages ENABLE ROW LEVEL SECURITY;
ALTER TABLE conversation_notes ENABLE ROW LEVEL SECURITY;
ALTER TABLE automation_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE broadcast_campaigns ENABLE ROW LEVEL SECURITY;

-- RLS Policy: each table only visible to its own organisation
CREATE POLICY users_org_isolation ON users
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

CREATE POLICY customers_org_isolation ON customers
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

CREATE POLICY conversations_org_isolation ON conversations
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

CREATE POLICY messages_org_isolation ON messages
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

CREATE POLICY notes_org_isolation ON conversation_notes
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

CREATE POLICY automation_org_isolation ON automation_rules
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

CREATE POLICY campaigns_org_isolation ON broadcast_campaigns
    USING (organisation_id = NULLIF(current_setting('app.current_organisation_id', TRUE), '')::UUID);

-- ============================================================
-- UPDATED_AT TRIGGER (auto-update on modification)
-- ============================================================
CREATE OR REPLACE FUNCTION update_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_organisations_updated_at BEFORE UPDATE ON organisations FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_users_updated_at BEFORE UPDATE ON users FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_customers_updated_at BEFORE UPDATE ON customers FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_conversations_updated_at BEFORE UPDATE ON conversations FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_messages_updated_at BEFORE UPDATE ON messages FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_automation_updated_at BEFORE UPDATE ON automation_rules FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_campaigns_updated_at BEFORE UPDATE ON broadcast_campaigns FOR EACH ROW EXECUTE FUNCTION update_updated_at();
CREATE TRIGGER trg_subscriptions_updated_at BEFORE UPDATE ON subscriptions FOR EACH ROW EXECUTE FUNCTION update_updated_at();