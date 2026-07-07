package com.whatsappbusinessos.modules.auth.entity;

/**
 * Platform roles — enforced at API and database layers.
 *
 * OWNER        → Full org control (billing, delete, configure)
 * ADMIN        → Near-full; cannot delete org or manage billing
 * SUPERVISOR   → Assign convos, view team metrics, escalations
 * AGENT        → Respond to assigned conversations only
 * SYSTEM_ADMIN → Internal platform admin; cross-tenant; internal use only
 */
public enum UserRole {
    OWNER,
    ADMIN,
    SUPERVISOR,
    AGENT,
    SYSTEM_ADMIN
}
