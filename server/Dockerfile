# syntax=docker/dockerfile:1.7

FROM eclipse-temurin:21.0.11_10-jdk-jammy@sha256:9d8dcf999b0bce2453e913823595a5ff2a4e8e9e5d5241b45280d0ff069818ec AS builder

WORKDIR /workspace
COPY . .
RUN chmod +x gradlew
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew :server:buildFatJar --no-daemon --console=plain --build-cache \
    -Pkotlin.native.ignoreDisabledTargets=true

FROM eclipse-temurin:21.0.11_10-jre-jammy@sha256:d63bd8d9b171999cbed8576f2c76e874dd4856791a358536e5c4d407e77edc13

LABEL org.opencontainers.image.title="Bincang Server" \
      org.opencontainers.image.description="Ktor REST and realtime backend for Bincang" \
      org.opencontainers.image.version="1.0.0"

RUN groupadd --gid 10001 bincang \
    && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin bincang

WORKDIR /app
COPY --from=builder --chown=10001:10001 /workspace/server/build/libs/*-all.jar /app/server.jar

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError -Djava.io.tmpdir=/tmp"

USER 10001:10001
EXPOSE 8081

ENTRYPOINT ["java", "-jar", "/app/server.jar"]
