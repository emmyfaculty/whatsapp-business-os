# ============================================================
# WhatsApp Business OS — Multi-stage Dockerfile
#
# Stage 1: Build (Maven + JDK 21)
# Stage 2: Runtime (JRE 21 slim — minimal attack surface)
#
# Build: docker build -t wbos-app:latest .
# Run:   docker run -p 8080:8080 --env-file .env wbos-app:latest
# ============================================================

# ── Stage 1: Build ───────────────────────────────────────────
FROM eclipse-temurin:21-jdk-alpine AS builder

WORKDIR /build

# Cache Maven dependencies before copying source
# (Layer cache is invalidated only when pom.xml changes)
COPY pom.xml .
RUN mvn dependency:go-offline -B 2>/dev/null || true

COPY src ./src

# Build without tests (tests run in CI pipeline separately)
RUN mvn clean package -DskipTests -B --no-transfer-progress

# ── Stage 2: Runtime ─────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime

# Security: run as non-root user
RUN addgroup -S wbos && adduser -S wbos -G wbos

WORKDIR /app

# Copy built JAR from builder stage
COPY --from=builder /build/target/whatsapp-business-os-*.jar app.jar

# Create logs directory
RUN mkdir -p /app/logs && chown -R wbos:wbos /app

USER wbos

# JVM tuning for containerised Spring Boot
# - UseContainerSupport: respect Docker memory limits
# - MaxRAMPercentage: use 75% of container RAM for heap
# - ExitOnOutOfMemoryError: fail fast on OOM (let orchestrator restart)
# - -Dfile.encoding: ensure consistent encoding
ENV JAVA_OPTS="-XX:+UseContainerSupport \
               -XX:MaxRAMPercentage=75.0 \
               -XX:+ExitOnOutOfMemoryError \
               -XX:+UseG1GC \
               -Djava.security.egd=file:/dev/./urandom \
               -Dfile.encoding=UTF-8"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD wget -qO- http://localhost:8080/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
