package com.whatsappbusinessos.modules.whatsapp.webhook;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.*;

/**
 * Servlet filter that caches the raw request body bytes for webhook endpoints.
 *
 * Problem:
 *   Spring's @RequestBody reads the InputStream once and closes it.
 *   HMAC signature validation requires the ORIGINAL raw bytes — not the
 *   parsed/re-serialised object (even minor whitespace differences break HMAC).
 *
 * Solution:
 *   This filter wraps HttpServletRequest for /api/v1/webhooks/* paths,
 *   reads the body into a byte array, stores it as a request attribute,
 *   and provides a new readable InputStream for Spring to parse.
 *
 * Usage in controllers:
 *   byte[] rawBody = (byte[]) request.getAttribute(RAW_BODY_ATTRIBUTE);
 *
 * Only applied to webhook paths (performance — skipping all other routes).
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RawBodyCachingFilter implements Filter {

    public static final String RAW_BODY_ATTRIBUTE = "WBOS_RAW_REQUEST_BODY";
    private static final String WEBHOOK_PATH_PREFIX = "/api/v1/webhooks";
    private static final String BILLING_WEBHOOK_PREFIX = "/api/v1/billing/webhooks";

    @Override
    public void doFilter(ServletRequest request, ServletResponse response,
                         FilterChain chain) throws IOException, ServletException {

        if (request instanceof HttpServletRequest httpRequest) {
            String path = httpRequest.getRequestURI();

            // Only cache body for webhook endpoints (avoid reading body on all requests)
            if ((path.startsWith(WEBHOOK_PATH_PREFIX) || path.startsWith(BILLING_WEBHOOK_PREFIX))
                    && "POST".equalsIgnoreCase(httpRequest.getMethod())) {

                CachedBodyHttpServletRequest cachedRequest =
                        new CachedBodyHttpServletRequest(httpRequest);
                chain.doFilter(cachedRequest, response);
                return;
            }
        }

        chain.doFilter(request, response);
    }

    /**
     * HttpServletRequestWrapper that reads the body once into a byte[],
     * then provides unlimited re-readable InputStreams from it.
     */
    static class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {

        private final byte[] cachedBody;

        CachedBodyHttpServletRequest(HttpServletRequest request) throws IOException {
            super(request);
            this.cachedBody = request.getInputStream().readAllBytes();
            // Store as attribute so controllers can access raw bytes
            request.setAttribute(RAW_BODY_ATTRIBUTE, cachedBody);
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(cachedBody);
            return new ServletInputStream() {
                @Override public boolean isFinished()    { return byteArrayInputStream.available() == 0; }
                @Override public boolean isReady()       { return true; }
                @Override public void setReadListener(ReadListener rl) {}
                @Override public int read()              { return byteArrayInputStream.read(); }
                @Override public int read(byte[] b, int off, int len) {
                    return byteArrayInputStream.read(b, off, len);
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream()));
        }

        public byte[] getCachedBody() {
            return cachedBody;
        }
    }
}
