# GitHub Actions builds and checks the JAR before this runtime image is built.
FROM eclipse-temurin:21-jre-jammy

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 haazy \
    && useradd --uid 10001 --gid haazy --no-create-home --shell /usr/sbin/nologin haazy

WORKDIR /app
COPY --chown=10001:10001 dist/app.jar /app/app.jar

ARG BUILD_REVISION=development
LABEL org.opencontainers.image.source="https://github.com/DGSWASAP/haazy-server" \
      org.opencontainers.image.revision="${BUILD_REVISION}"

ENV TZ=Asia/Seoul \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70.0 -XX:+ExitOnOutOfMemoryError -Duser.timezone=Asia/Seoul"

USER 10001:10001
EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=4 \
    CMD code="$(curl --silent --output /dev/null --write-out '%{http_code}' --max-time 3 http://127.0.0.1:8080/)" \
        && case "$code" in 200|401|403) exit 0 ;; *) exit 1 ;; esac

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
