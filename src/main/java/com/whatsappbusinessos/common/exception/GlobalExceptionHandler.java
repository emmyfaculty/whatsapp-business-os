package com.whatsappbusinessos.common.exception;

import com.whatsappbusinessos.common.response.ApiError;
import com.whatsappbusinessos.common.response.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;
import java.util.UUID;

/**
 * Centralised exception → HTTP response mapping.
 *
 * Ensures every exception produces an ApiResponse envelope with:
 * - Correct HTTP status code
 * - Machine-readable error code
 * - Human-readable message (never stack traces in production)
 * - Request correlation ID for support tracing
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    // ── Domain Exceptions ──────────────────────────────────────

    @ExceptionHandler(WbosExceptions.WbosException.class)
    public ResponseEntity<ApiResponse<Void>> handleWbosException(
            WbosExceptions.WbosException ex, HttpServletRequest request) {

        String requestId = getOrGenerateRequestId(request);
        log.warn("Domain exception [{}] on {} {}: {}",
                ex.getErrorCode(), request.getMethod(), request.getRequestURI(), ex.getMessage());

        return ResponseEntity
                .status(ex.getStatus())
                .body(ApiResponse.error(ApiError.builder()
                        .code(ex.getErrorCode())
                        .message(ex.getMessage())
                        .requestId(requestId)
                        .build()));
    }

    // ── Bean Validation (@Valid) ───────────────────────────────

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidationException(
            MethodArgumentNotValidException ex, HttpServletRequest request) {

        String requestId = getOrGenerateRequestId(request);
        List<ApiError.FieldError> fieldErrors = ex.getBindingResult()
                .getAllErrors()
                .stream()
                .map(error -> {
                    if (error instanceof FieldError fe) {
                        return ApiError.FieldError.builder()
                                .field(fe.getField())
                                .message(fe.getDefaultMessage())
                                .rejectedValue(fe.getRejectedValue())
                                .build();
                    }
                    return ApiError.FieldError.builder()
                            .field(error.getObjectName())
                            .message(error.getDefaultMessage())
                            .build();
                })
                .toList();

        log.warn("Validation failed on {} {}: {} field errors",
                request.getMethod(), request.getRequestURI(), fieldErrors.size());

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(ApiError.builder()
                        .code("VALIDATION_FAILED")
                        .message("Request validation failed. Check the 'details' field.")
                        .details(fieldErrors)
                        .requestId(requestId)
                        .build()));
    }

    // ── Type Mismatch (bad path/query params) ─────────────────

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex, HttpServletRequest request) {

        String message = String.format("Parameter '%s' must be of type %s",
                ex.getName(), ex.getRequiredType() != null ? ex.getRequiredType().getSimpleName() : "unknown");

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(ApiError.builder()
                        .code("INVALID_PARAMETER")
                        .message(message)
                        .requestId(getOrGenerateRequestId(request))
                        .build()));
    }

    // ── Spring Security ───────────────────────────────────────

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> handleSpringAuthentication(
            AuthenticationException ex, HttpServletRequest request) {

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error(ApiError.builder()
                        .code("AUTHENTICATION_REQUIRED")
                        .message("Authentication is required to access this resource.")
                        .requestId(getOrGenerateRequestId(request))
                        .build()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> handleSpringAccessDenied(
            AccessDeniedException ex, HttpServletRequest request) {

        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.error(ApiError.builder()
                        .code("ACCESS_DENIED")
                        .message("You do not have permission to access this resource.")
                        .requestId(getOrGenerateRequestId(request))
                        .build()));
    }

    // ── Catch-All ─────────────────────────────────────────────

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneric(
            Exception ex, HttpServletRequest request) {

        String requestId = getOrGenerateRequestId(request);
        // Log full stack trace internally — never expose to client
        log.error("Unexpected error [requestId={}] on {} {}: ",
                requestId, request.getMethod(), request.getRequestURI(), ex);

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error(ApiError.builder()
                        .code("INTERNAL_ERROR")
                        .message("An unexpected error occurred. Our team has been notified. Reference: " + requestId)
                        .requestId(requestId)
                        .build()));
    }

    // ── Helpers ───────────────────────────────────────────────

    private String getOrGenerateRequestId(HttpServletRequest request) {
        String id = request.getHeader("X-Request-ID");
        return (id != null && !id.isBlank()) ? id : UUID.randomUUID().toString();
    }
}
