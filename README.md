# WhatsApp Business OS — Backend

> SaaS platform enabling Nigerian SMEs to manage customer communications, sales pipelines, and business automation entirely through WhatsApp.

---

## Table of Contents

- [Architecture](#architecture)
- [Technology Stack](#technology-stack)
- [Module Structure](#module-structure)
- [Quick Start](#quick-start)
- [Environment Variables](#environment-variables)
- [API Documentation](#api-documentation)
- [Running Tests](#running-tests)
- [Database Migrations](#database-migrations)
- [BSP Provider Configuration](#bsp-provider-configuration)
- [Security Model](#security-model)
- [Development Guidelines](#development-guidelines)
- [Phase Roadmap](#phase-roadmap)

---

## Architecture

```
┌─────────────────────────────────────────────────────────────────┐
│                    WhatsApp Business OS                         │
│                   Modular Monolith (Phase 1–2)                  │
├─────────────────────────────────────────────────────────────────┤
│                                                                  │
│  ┌──────────┐  ┌──────────┐  ┌────────────┐  ┌─────────────┐  │
│  │   Auth   │  │   Org    │  │   Inbox    │  │  Customer   │  │
│  │  Module  │  │  Module  │  │   Module   │  │  CRM Module │  │
│  └──────────┘  └──────────┘  └────────────┘  └─────────────┘  │
│                                                                  │
│  ┌──────────┐  ┌──────────┐  ┌────────────┐  ┌─────────────┐  │
│  │Automation│  │Broadcast │  │ Analytics  │  │  Billing    │  │
│  │  Module  │  │  Module  │  │   Module   │  │   Module    │  │
│  └──────────┘  └──────────┘  └────────────┘  └─────────────┘  │
│                                                                  │
│  ┌─────────────────────────────────────────────────────────┐   │
│  │              WhatsApp BSP Abstraction Layer              │   │
│  │   WhatsAppBspClient (interface)                         │   │
│  │   ├── MockBspClient        (dev/test)                   │   │
│  │   ├── ThreeSixtyBspClient  (360Dialog)                  │   │
│  │   ├── TwilioBspClient      (Twilio)                     │   │
│  │   └── InteraktBspClient    (Interakt)                   │   │
│  └─────────────────────────────────────────────────────────┘   │
│                                                                  │
│  ┌─────────────────────────────────────────────────────────┐   │
│  │                  Common Layer                           │   │
│  │  GlobalExceptionHandler │ ApiResponse │ BaseEntity      │   │
│  │  SecurityUtils │ WbosExceptions │ PagedResponse         │   │
│  └─────────────────────────────────────────────────────────┘   │
│                                                                  │
├──────────────┬──────────────────┬───────────────────────────────┤
│  PostgreSQL  │      Redis       │         RabbitMQ              │
│  (RLS/JSONB) │  (Cache/PubSub)  │  (Webhooks/Broadcasts/Notif) │
└──────────────┴──────────────────┴───────────────────────────────┘
```

### Multi-Tenant Data Flow

```
HTTP Request
    │
    ├─► JwtAuthenticationFilter
    │       └─► Extract userId + organisationId from JWT claims
    │
    ├─► Spring Security (RBAC via @PreAuthorize)
    │
    ├─► Controller → Service
    │       └─► SecurityUtils.assertSameOrganisation(orgId)
    │                   └─► CrossTenantAccessException if mismatch
    │
    └─► Repository → PostgreSQL
            └─► RLS policy enforces organisation_id isolation
                at database level (defence-in-depth)
```

### Inbound WhatsApp Message Flow

```
Meta Webhook POST
    │
    ▼
WebhookController.receiveWebhook()
    │  validates HMAC-SHA256 signature
    │
    ▼
MessageService.processInboundMessage()
    ├─► Upsert Customer (create on first contact)
    ├─► Find or create open Conversation
    ├─► Deduplicate via waMessageId
    ├─► Persist Message
    ├─► Mark message read (sends read receipt)
    └─► AutomationService.evaluateForInboundMessage()
            ├─► Load active rules (sorted by priority)
            ├─► Match trigger conditions
            └─► Execute action (SEND_MESSAGE / ASSIGN / TAG)
```

---

## Technology Stack

| Layer | Technology | Version | Rationale |
|---|---|---|---|
| Runtime | Java | 21 | LTS, virtual threads, modern APIs |
| Framework | Spring Boot | 3.2.x | Mature, excellent ecosystem |
| Security | Spring Security + JWT (HS256) | — | Stateless, scalable |
| ORM | Spring Data JPA + Hibernate | 6.x | Type-safe, RLS-compatible |
| Database | PostgreSQL | 16 | JSONB, RLS, full-text search |
| Cache | Redis | 7 | Session, rate limits, analytics TTL |
| Messaging | RabbitMQ | 3.12 | Async webhooks, broadcasts, notifs |
| API Docs | SpringDoc (OpenAPI 3.0) | 2.5.x | Auto-generated, try-it-out UI |
| Mapping | MapStruct | 1.5.x | Compile-time, zero-reflection |
| Testing | JUnit 5 + Mockito + Testcontainers | — | Real infra tests |
| Build | Maven | 3.9.x | Dependency management, plugins |
| Container | Docker + Docker Compose | 24+ | Consistent environments |
| CI/CD | GitHub Actions | — | Automated quality gates |

---

## Module Structure

```
src/main/java/com/whatsappbusinessos/
│
├── WhatsAppBusinessOsApplication.java          ← Entry point
│
├── common/
│   ├── entity/BaseEntity.java                  ← UUID PK + organisation_id + JPA audit
│   ├── exception/
│   │   ├── WbosExceptions.java                 ← All domain exception types
│   │   └── GlobalExceptionHandler.java         ← Maps exceptions → ApiResponse
│   ├── response/
│   │   ├── ApiResponse.java                    ← Standard envelope { success, data, error }
│   │   ├── ApiError.java                       ← { code, message, details[], requestId }
│   │   └── PagedResponse.java                  ← Pagination wrapper
│   └── util/SecurityUtils.java                 ← Extract user/org from SecurityContext
│
├── config/
│   ├── AppProperties.java                      ← Typed app.* property binding
│   ├── SecurityConfig.java                     ← JWT filter chain, CORS, RBAC
│   ├── OpenApiConfig.java                      ← Swagger UI + security scheme
│   ├── CacheConfig.java                        ← Redis cache with named TTLs
│   ├── MessagingConfig.java                    ← RabbitMQ topology + async executors
│   ├── JpaAuditingConfig.java                  ← createdBy/updatedBy from SecurityContext
│   └── ScheduledTasks.java                     ← Token cleanup, SLA checks, campaign launch
│
├── modules/
│   ├── auth/                                   ← MODULE 1: Authentication & Authorization
│   │   ├── controller/AuthController.java
│   │   ├── service/AuthService.java
│   │   ├── security/
│   │   │   ├── JwtService.java                 ← Token generation + validation
│   │   │   ├── JwtAuthenticationFilter.java    ← Per-request JWT validation
│   │   │   ├── WbosUserDetails.java            ← userId + organisationId + role
│   │   │   └── WbosUserDetailsService.java     ← Loads user from DB
│   │   ├── entity/{User, RefreshToken, UserRole}
│   │   ├── dto/AuthDtos.java
│   │   └── repository/{UserRepository, RefreshTokenRepository}
│   │
│   ├── organisation/                           ← MODULE 2: Org & Team Management
│   │   ├── controller/OrganisationController.java
│   │   ├── service/OrganisationService.java
│   │   ├── entity/Organisation.java
│   │   ├── dto/OrganisationDtos.java
│   │   └── repository/OrganisationRepository.java
│   │
│   ├── whatsapp/                               ← MODULE 3: WhatsApp BSP Integration
│   │   ├── controller/WebhookController.java   ← Meta webhook receiver
│   │   ├── client/
│   │   │   ├── WhatsAppBspClient.java          ← BSP interface (swap providers)
│   │   │   └── MockBspClient.java              ← Dev/test implementation
│   │   └── dto/WhatsAppDtos.java               ← Message types + webhook payloads
│   │
│   ├── inbox/                                  ← MODULE 4: Shared Team Inbox
│   │   ├── controller/InboxController.java
│   │   ├── service/
│   │   │   ├── InboxService.java               ← Conversation lifecycle
│   │   │   └── MessageService.java             ← Send + inbound processing
│   │   ├── entity/{Conversation, Message}
│   │   ├── dto/InboxDtos.java
│   │   └── repository/
│   │       ├── ConversationRepository.java
│   │       ├── ConversationRepositoryCustom.java
│   │       ├── ConversationRepositoryImpl.java ← JPA Criteria API dynamic queries
│   │       └── MessageRepository.java
│   │
│   ├── customer/                               ← MODULE 5: Customer CRM
│   │   ├── controller/CustomerController.java
│   │   ├── service/CustomerService.java
│   │   ├── entity/Customer.java
│   │   ├── dto/CustomerDtos.java
│   │   └── repository/CustomerRepository.java
│   │
│   ├── automation/                             ← MODULE 6: Automation Engine
│   │   ├── controller/AutomationController.java
│   │   ├── service/AutomationService.java      ← Rule eval + action execution
│   │   ├── entity/AutomationRule.java
│   │   ├── dto/AutomationDtos.java
│   │   └── repository/AutomationRuleRepository.java
│   │
│   ├── broadcast/                              ← MODULE 7: Broadcast Campaigns
│   │   ├── controller/BroadcastController.java
│   │   ├── service/BroadcastService.java       ← Async delivery engine
│   │   ├── entity/BroadcastCampaign.java
│   │   ├── dto/BroadcastDtos.java
│   │   └── repository/BroadcastCampaignRepository.java
│   │
│   ├── analytics/                              ← MODULE 8: Analytics & Reporting
│   │   ├── controller/AnalyticsController.java
│   │   ├── service/AnalyticsService.java       ← Redis-cached dashboard metrics
│   │   └── dto/AnalyticsDtos.java
│   │
│   └── billing/                                ← MODULE 9: Billing (Phase 2)
│       └── [Paystack/Flutterwave integration — Phase 2]
│
└── resources/
    ├── application.yml                         ← Main config
    ├── application-dev.yml                     ← Dev overrides
    └── db/migration/
        ├── V1__baseline_schema.sql             ← Full schema + RLS policies + indexes
        └── V2__seed_data.sql                   ← Plan feature flags
```

---

## Quick Start

### Prerequisites

- Java 21+
- Docker & Docker Compose
- Maven 3.9+

### 1. Clone and start infrastructure

```bash
git clone https://github.com/your-org/whatsapp-business-os.git
cd whatsapp-business-os

# Start PostgreSQL, Redis, RabbitMQ
docker compose up -d postgres redis rabbitmq

# Wait for health checks (about 15 seconds)
docker compose ps
```

### 2. Run the application

```bash
# Development mode (Mock BSP — no real WhatsApp needed)
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

### 3. Verify it's running

```bash
# Health check
curl http://localhost:8080/actuator/health

# Swagger UI
open http://localhost:8080/swagger-ui.html
```

### 4. Register your first user

```bash
curl -X POST http://localhost:8080/api/v1/auth/register \
  -H "Content-Type: application/json" \
  -d '{
    "firstName": "Chidi",
    "lastName": "Okonkwo",
    "email": "chidi@logistics.ng",
    "password": "Secure@123",
    "organisationName": "SwiftExpress Logistics Ltd"
  }'
```

### 5. Login and get JWT

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{
    "email": "chidi@logistics.ng",
    "password": "Secure@123"
  }'
```

Use the `accessToken` from the response as:
```
Authorization: Bearer <accessToken>
```

---

## Environment Variables

| Variable | Default | Description |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/whatsapp_business_os` | PostgreSQL JDBC URL |
| `DB_USERNAME` | `wbos` | Database username |
| `DB_PASSWORD` | `wbos_dev` | Database password |
| `REDIS_HOST` | `localhost` | Redis host |
| `REDIS_PORT` | `6379` | Redis port |
| `RABBITMQ_HOST` | `localhost` | RabbitMQ host |
| `RABBITMQ_USERNAME` | `guest` | RabbitMQ username |
| `RABBITMQ_PASSWORD` | `guest` | RabbitMQ password |
| `JWT_SECRET` | *(dev default)* | **CHANGE IN PRODUCTION** — min 256-bit secret |
| `JWT_ACCESS_EXPIRY_MS` | `900000` | Access token expiry (15 min) |
| `JWT_REFRESH_EXPIRY_MS` | `604800000` | Refresh token expiry (7 days) |
| `BSP_PROVIDER` | `mock` | WhatsApp BSP: `mock`, `threesixty`, `twilio`, `interakt` |
| `BSP_API_BASE_URL` | — | BSP API endpoint |
| `BSP_API_KEY` | — | BSP API key |
| `BSP_WEBHOOK_VERIFY_TOKEN` | `dev-webhook-token` | Meta webhook verify token |
| `BSP_WEBHOOK_SECRET` | — | HMAC secret for webhook signature |
| `PAYSTACK_SECRET_KEY` | — | Paystack secret key (Phase 2) |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:3000` | Comma-separated frontend origins |
| `SERVER_PORT` | `8080` | HTTP port |

---

## API Documentation

Full interactive documentation at: **http://localhost:8080/swagger-ui.html**

### Endpoint Summary

| Method | Path | Auth | Description |
|---|---|---|---|
| POST | `/api/v1/auth/register` | Public | Register new user + organisation |
| POST | `/api/v1/auth/login` | Public | Login → JWT tokens |
| POST | `/api/v1/auth/refresh` | Public | Refresh access token |
| POST | `/api/v1/auth/logout` | Public | Revoke refresh token |
| GET | `/api/v1/auth/verify-email` | Public | Verify email address |
| POST | `/api/v1/auth/password-reset` | Public | Request password reset |
| POST | `/api/v1/auth/password-reset/confirm` | Public | Confirm password reset |
| GET | `/api/v1/organisations/{id}` | JWT | Get organisation |
| PUT | `/api/v1/organisations/{id}` | OWNER/ADMIN | Update organisation |
| POST | `/api/v1/organisations/{id}/invitations` | OWNER/ADMIN | Invite agent |
| GET | `/api/v1/organisations/{id}/agents` | JWT | List agents |
| PATCH | `/api/v1/organisations/{id}/agents/{agentId}` | OWNER/ADMIN | Update agent |
| GET | `/api/v1/conversations` | JWT | List conversations (filterable) |
| GET | `/api/v1/conversations/{id}` | JWT | Get conversation + messages |
| PATCH | `/api/v1/conversations/{id}/assign` | SUPERVISOR+ | Assign conversation |
| PATCH | `/api/v1/conversations/{id}/status` | JWT | Update status |
| POST | `/api/v1/conversations/{id}/notes` | JWT | Add internal note |
| POST | `/api/v1/conversations/{id}/messages` | JWT | Send message |
| GET | `/api/v1/customers` | JWT | List/search customers |
| GET | `/api/v1/customers/{id}` | JWT | Get customer profile |
| PUT | `/api/v1/customers/{id}` | JWT | Update customer |
| POST | `/api/v1/customers/{id}/opt-out` | JWT | Opt customer out of broadcasts |
| GET | `/api/v1/automation/rules` | JWT | List automation rules |
| POST | `/api/v1/automation/rules` | OWNER/ADMIN | Create rule |
| PUT | `/api/v1/automation/rules/{id}` | OWNER/ADMIN | Update rule |
| DELETE | `/api/v1/automation/rules/{id}` | OWNER/ADMIN | Delete rule |
| GET | `/api/v1/broadcasts` | OWNER/ADMIN | List campaigns |
| POST | `/api/v1/broadcasts` | OWNER/ADMIN | Create campaign |
| GET | `/api/v1/broadcasts/{id}` | OWNER/ADMIN | Get campaign + metrics |
| POST | `/api/v1/broadcasts/{id}/send` | OWNER/ADMIN | Launch campaign |
| POST | `/api/v1/broadcasts/{id}/pause` | OWNER/ADMIN | Pause campaign |
| GET | `/api/v1/analytics/dashboard` | SUPERVISOR+ | Executive dashboard |
| GET | `/api/v1/analytics/agents/{id}` | SUPERVISOR+ | Agent performance |
| GET | `/api/v1/webhooks/whatsapp` | Public | Meta webhook verification |
| POST | `/api/v1/webhooks/whatsapp` | Public (HMAC-signed) | Receive WhatsApp events |
| POST | `/api/v1/webhooks/paystack` | Public (HMAC-signed) | Receive payment events |

---

## Running Tests

```bash
# All tests (requires Docker for Testcontainers)
mvn test

# Unit tests only (no Docker required)
mvn test -Dtest="**/*Test" -DfailIfNoTests=false

# Integration tests only
mvn test -Dtest="**/*IntegrationTest" -DfailIfNoTests=false

# Specific module
mvn test -Dtest="AuthIntegrationTest"

# With coverage report (opens at target/site/jacoco/index.html)
mvn test jacoco:report
open target/site/jacoco/index.html
```

### Test Coverage Requirement

The CI pipeline enforces **80% line coverage** (excluding DTOs, entities, config, and the main application class). The JaCoCo check will fail the build if coverage drops below this threshold.

### Test Organization

| Test Class | Type | What It Tests |
|---|---|---|
| `AuthIntegrationTest` | Integration | Full auth flows with real DB |
| `WebhookIntegrationTest` | Integration | Inbound message processing E2E |
| `JwtServiceTest` | Unit | Token generation, expiry, claims |
| `InboxServiceTest` | Unit | Conversation lifecycle, notes, tags |
| `AutomationServiceTest` | Unit | Rule matching, action execution |

---

## Database Migrations

Flyway manages all schema changes. Never modify existing migration files.

```bash
# Apply pending migrations
mvn flyway:migrate

# Check migration status
mvn flyway:info

# Validate migrations match schema
mvn flyway:validate
```

### Migration Naming Convention

```
V{version}__{description}.sql
V1__baseline_schema.sql
V2__seed_data.sql
V3__add_quick_replies_table.sql   ← next migration
```

### Row-Level Security

Every business entity table has an RLS policy enforcing `organisation_id` isolation:

```sql
-- Application sets this at connection time
SET app.current_organisation_id = 'uuid-here';

-- RLS policy (automatically applied to all queries)
CREATE POLICY org_isolation ON conversations
    USING (organisation_id = current_setting('app.current_organisation_id')::UUID);
```

This provides **defence-in-depth**: even if application-layer tenant checks fail, the database itself blocks cross-tenant access.

---

## BSP Provider Configuration

The platform abstracts all WhatsApp API calls behind `WhatsAppBspClient`. Switch providers without touching business logic:

```yaml
# application.yml
app:
  whatsapp:
    bsp-provider: mock         # Development (default)
    # bsp-provider: threesixty  # 360Dialog
    # bsp-provider: twilio      # Twilio
    # bsp-provider: interakt    # Interakt
    api-base-url: https://waba.360dialog.io
    api-key: ${BSP_API_KEY}
    webhook-verify-token: ${BSP_WEBHOOK_VERIFY_TOKEN}
    webhook-secret: ${BSP_WEBHOOK_SECRET}
```

### Adding a New BSP Provider

1. Create `ThreeSixtyBspClient implements WhatsAppBspClient`
2. Annotate with `@ConditionalOnProperty(name = "app.whatsapp.bsp-provider", havingValue = "threesixty")`
3. Implement all interface methods using the BSP's REST API
4. Write unit tests against the interface contract
5. Set `BSP_PROVIDER=threesixty` in environment

No other code changes required.

---

## Security Model

### JWT Flow

```
Register → [email verification] → Login
  └─► POST /auth/login
        └─► { accessToken (15min), refreshToken (7 days) }

Every request:
  Authorization: Bearer <accessToken>

Token refresh (silent, before expiry):
  POST /auth/refresh { refreshToken }
    └─► { new accessToken, new refreshToken }  ← old refreshToken revoked
```

### Role Hierarchy

| Role | Capabilities |
|---|---|
| `OWNER` | All permissions including billing, org deletion, role assignment |
| `ADMIN` | All except billing and org deletion |
| `SUPERVISOR` | Assign conversations, view all conversations, team metrics |
| `AGENT` | Respond to assigned conversations only |
| `SYSTEM_ADMIN` | Cross-tenant access (internal platform use only) |

### Brute-Force Protection

- 5 failed login attempts → 15-minute account lockout
- Tracked in `users.failed_login_attempts` and `users.locked_until`
- Reset on successful login

---

## Development Guidelines

### Adding a New Module

1. Create package: `modules/{name}/{controller,service,dto,entity,repository}/`
2. Entity extends `BaseEntity` (inherits UUID PK + organisation_id + auditing)
3. Create Flyway migration for new tables
4. Write service with `@Transactional(readOnly = true)` default, `@Transactional` on write methods
5. Annotate controllers with `@Tag` for Swagger grouping
6. Write unit tests for service, integration tests for controller
7. Verify 80% coverage gate passes

### Coding Conventions

```java
// ✅ Service layer — always verify tenant ownership
Customer customer = customerRepository.findById(id)
    .filter(c -> c.getOrganisationId().equals(organisationId))
    .orElseThrow(() -> new ResourceNotFoundException("Customer", id));

// ✅ Never expose stack traces to API consumers
// GlobalExceptionHandler converts all exceptions to ApiResponse

// ✅ All response types use ApiResponse<T> wrapper
return ResponseEntity.ok(ApiResponse.success(data, "Optional message"));

// ✅ Paginated responses use PagedResponse<T>
return ResponseEntity.ok(ApiResponse.success(PagedResponse.of(page)));

// ✅ Role checks — prefer @PreAuthorize at service layer
@PreAuthorize("hasAnyAuthority('OWNER', 'ADMIN')")
public void sensitiveOperation() { ... }
```

### Git Branch Strategy

```
main          ← production releases only
develop       ← integration branch (auto-deploys to dev)
feature/...   ← feature branches off develop
release/v1.x  ← release candidates (auto-deploys to staging)
hotfix/...    ← emergency production fixes off main
```

---

## Phase Roadmap

### Phase 1 — MVP (Months 1–3) ✅ Scaffolded
- [x] Auth module (JWT, RBAC, email verification, password reset)
- [x] Organisation & team management
- [x] WhatsApp BSP abstraction layer (Mock + interface for real providers)
- [x] Shared team inbox (conversations, messages, notes, tags)
- [x] Customer CRM (auto-created, labels, custom fields)
- [x] Automation engine (keyword, first-message, away-hours rules)
- [x] Basic analytics dashboard
- [ ] Email notifications (SMTP integration)
- [ ] Paystack billing integration

### Phase 2 — Growth (Months 4–6)
- [ ] Broadcast campaigns with template enforcement
- [ ] Paystack + Flutterwave billing
- [ ] Advanced analytics (agent performance, SLA reports, CSV export)
- [ ] Mobile-responsive PWA frontend
- [ ] RabbitMQ-backed reliable broadcast delivery (replacing @Async)
- [ ] Rate limiting via Bucket4j + Redis

### Phase 3 — Scale (Months 7–12)
- [ ] AI Reply Assistant (Claude API integration)
- [ ] API marketplace & third-party webhooks
- [ ] Shopify / WooCommerce integrations
- [ ] Instagram DM + Telegram channels
- [ ] Elasticsearch for full-text search at scale
- [ ] Kubernetes migration (AWS EKS)

### Phase 4 — Expand (Months 13–36)
- [ ] Ghana, Kenya, South Africa localisation
- [ ] In-app payment collection
- [ ] Enterprise SSO (SAML/OIDC)
- [ ] Voice integration
- [ ] White-labelling for enterprise clients
