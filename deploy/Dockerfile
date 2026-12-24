FROM eclipse-temurin:21-jre

LABEL org.opencontainers.image.source="https://github.com/Yug-Shevarkar/resilient-api-gateway"

RUN useradd --system --uid 1001 --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app

ARG JAR_FILE
COPY ${JAR_FILE} /app/app.jar

USER app
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]