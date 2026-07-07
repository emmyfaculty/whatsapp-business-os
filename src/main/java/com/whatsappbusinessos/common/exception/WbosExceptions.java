package com.whatsappbusinessos.common.exception;

import org.springframework.http.HttpStatus;

/**
 * Hierarchy of domain exceptions for WhatsApp Business OS.
 *
 * All exceptions extend WbosException (the platform base exception)
 * and are mapped to HTTP responses by GlobalExceptionHandler.
 *
 * Convention:
 *   - 4xx = client errors (bad input, auth, business rule violations)
 *   - 5xx = server/infrastructure errors
 */
public final class WbosExceptions {

    // Prevent instantiation — this class is a namespace for exception types
    private WbosExceptions() {}

    // ═══════════════════════════════════════════════════════════
    // BASE
    // ═══════════════════════════════════════════════════════════

    public static class WbosException extends RuntimeException {
        private final HttpStatus status;
        private final String errorCode;

        public WbosException(String message, HttpStatus status, String errorCode) {
            super(message);
            this.status = status;
            this.errorCode = errorCode;
        }

        public WbosException(String message, HttpStatus status, String errorCode, Throwable cause) {
            super(message, cause);
            this.status = status;
            this.errorCode = errorCode;
        }

        public HttpStatus getStatus() { return status; }
        public String getErrorCode() { return errorCode; }
    }

    // ═══════════════════════════════════════════════════════════
    // 400 — BAD REQUEST
    // ═══════════════════════════════════════════════════════════

    public static class InvalidRequestException extends WbosException {
        public InvalidRequestException(String message) {
            super(message, HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        }
    }

    public static class DuplicateResourceException extends WbosException {
        public DuplicateResourceException(String resource, String field, Object value) {
            super(String.format("%s with %s '%s' already exists", resource, field, value),
                    HttpStatus.CONFLICT, "DUPLICATE_RESOURCE");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 401 — UNAUTHORIZED
    // ═══════════════════════════════════════════════════════════

    public static class AuthenticationException extends WbosException {
        public AuthenticationException(String message) {
            super(message, HttpStatus.UNAUTHORIZED, "AUTHENTICATION_FAILED");
        }
    }

    public static class InvalidTokenException extends WbosException {
        public InvalidTokenException(String detail) {
            super("Token is invalid or expired: " + detail, HttpStatus.UNAUTHORIZED, "INVALID_TOKEN");
        }
    }

    public static class AccountLockedException extends WbosException {
        public AccountLockedException() {
            super("Account temporarily locked due to too many failed login attempts. Try again in 15 minutes.",
                    HttpStatus.UNAUTHORIZED, "ACCOUNT_LOCKED");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 403 — FORBIDDEN
    // ═══════════════════════════════════════════════════════════

    public static class AccessDeniedException extends WbosException {
        public AccessDeniedException(String resource) {
            super("Access denied to resource: " + resource, HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        }

        public AccessDeniedException() {
            super("You do not have permission to perform this action.", HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        }
    }

    public static class CrossTenantAccessException extends WbosException {
        public CrossTenantAccessException() {
            super("Cross-tenant data access is strictly prohibited.",
                    HttpStatus.FORBIDDEN, "CROSS_TENANT_ACCESS");
        }
    }

    public static class SubscriptionPlanException extends WbosException {
        public SubscriptionPlanException(String feature) {
            super("Feature '" + feature + "' is not available on your current plan. Please upgrade.",
                    HttpStatus.FORBIDDEN, "PLAN_RESTRICTION");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 404 — NOT FOUND
    // ═══════════════════════════════════════════════════════════

    public static class ResourceNotFoundException extends WbosException {
        public ResourceNotFoundException(String resource, Object id) {
            super(String.format("%s with id '%s' not found", resource, id),
                    HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        }

        public ResourceNotFoundException(String message) {
            super(message, HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 409 — CONFLICT / BUSINESS RULE
    // ═══════════════════════════════════════════════════════════

    public static class BusinessRuleException extends WbosException {
        public BusinessRuleException(String message) {
            super(message, HttpStatus.CONFLICT, "BUSINESS_RULE_VIOLATION");
        }
    }

    public static class EmailNotVerifiedException extends WbosException {
        public EmailNotVerifiedException() {
            super("Email address not verified. Please check your inbox and verify your email.",
                    HttpStatus.CONFLICT, "EMAIL_NOT_VERIFIED");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 422 — UNPROCESSABLE
    // ═══════════════════════════════════════════════════════════

    public static class WhatsAppApiException extends WbosException {
        public WhatsAppApiException(String message) {
            super("WhatsApp API error: " + message, HttpStatus.UNPROCESSABLE_ENTITY, "WHATSAPP_API_ERROR");
        }

        public WhatsAppApiException(String message, Throwable cause) {
            super("WhatsApp API error: " + message, HttpStatus.UNPROCESSABLE_ENTITY, "WHATSAPP_API_ERROR", cause);
        }
    }

    public static class WebhookValidationException extends WbosException {
        public WebhookValidationException(String detail) {
            super("Webhook signature validation failed: " + detail,
                    HttpStatus.UNPROCESSABLE_ENTITY, "WEBHOOK_VALIDATION_FAILED");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 429 — RATE LIMIT
    // ═══════════════════════════════════════════════════════════

    public static class RateLimitExceededException extends WbosException {
        public RateLimitExceededException() {
            super("Rate limit exceeded. Please slow down your requests.",
                    HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMIT_EXCEEDED");
        }
    }

    // ═══════════════════════════════════════════════════════════
    // 500 — INTERNAL ERRORS
    // ═══════════════════════════════════════════════════════════

    public static class InternalPlatformException extends WbosException {
        public InternalPlatformException(String message, Throwable cause) {
            super(message, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", cause);
        }
    }
}
