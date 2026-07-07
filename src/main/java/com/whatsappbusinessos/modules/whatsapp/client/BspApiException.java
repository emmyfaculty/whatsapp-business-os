package com.whatsappbusinessos.modules.whatsapp.client;

import lombok.Getter;

/**
 * Thrown when a BSP API call returns an error response.
 *
 * Carries the HTTP status code and the provider's error code/message
 * so callers can decide whether to retry, alert, or surface to the user.
 *
 * Error codes from Meta Cloud API:
 *   100  — Invalid parameter
 *   131030 — Rate limit hit
 *   131047 — Re-engagement message (24h window expired)
 *   131051 — Unknown user (number not on WhatsApp)
 *   131052 — Media download error
 */
@Getter
public class BspApiException extends RuntimeException {

    private final int httpStatus;
    private final String errorCode;
    private final String errorTitle;

    public BspApiException(String message, int httpStatus, String errorCode, String errorTitle) {
        super(message);
        this.httpStatus  = httpStatus;
        this.errorCode   = errorCode;
        this.errorTitle  = errorTitle;
    }

    public BspApiException(String message, int httpStatus) {
        this(message, httpStatus, "UNKNOWN", message);
    }

    /** True for transient errors that may succeed on retry */
    public boolean isRetryable() {
        return httpStatus == 429 || httpStatus >= 500 ||
               "131030".equals(errorCode);  // Meta rate limit
    }

    /** True when the recipient's number cannot receive messages */
    public boolean isUndeliverable() {
        return "131051".equals(errorCode) ||   // not on WhatsApp
               "131026".equals(errorCode);     // message undeliverable
    }
}
