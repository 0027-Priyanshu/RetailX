# syntax=docker/dockerfile:1

# ---- Stage 1: Build executable Spring Boot JAR ----
FROM eclipse-temurin:21-jdk AS builder
WORKDIR /workspace

COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies || true

COPY src ./src
RUN ./gradlew --no-daemon clean bootJar -x test

# ---- Stage 2: Minimal non-root runtime image ----
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 1001 retailhigh \
    && useradd --system --uid 1001 --gid retailhigh --shell /usr/sbin/nologin retailhigh

COPY --from=builder --chown=retailhigh:retailhigh /workspace/build/libs/*.jar /app/retailhigh.jar

USER retailhigh:retailhigh

EXPOSE 8080

ENV SERVER_PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/./urandom"

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=5 \
    CMD curl -fsS http://127.0.0.1:${SERVER_PORT}/api/v1/health || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/retailhigh.jar"]
