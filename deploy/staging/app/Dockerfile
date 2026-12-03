FROM eclipse-temurin:17.0.21.1_2-jre-noble

RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --home-dir /app app \
 && mkdir -p /app/config /app/data/logs /app/data/blobs /app/data/uploads /var/log/apps \
 && chown -R app:app /app /var/log/apps

COPY --chown=app:app online-banking.jar /app/online-banking.jar
COPY --chown=app:app online-banking.yaml /app/config/online-banking.yaml

USER app
WORKDIR /app

# The US locale is deliberate: the app formats amounts with the JVM's default locale. Times are
# Zimbabwe's, the market this serves (timestamps are stored in JVM-local time, and the RTGS notice
# window is a JVM-local cron).
ENV TZ=Africa/Harare \
    JAVA_TOOL_OPTIONS="-Duser.language=en -Duser.country=US -Duser.timezone=Africa/Harare -XX:MaxRAMPercentage=70"

# "local" only sends the log to the console (logback-spring.xml), so "docker compose logs" shows it.
ENTRYPOINT ["java", "-jar", "/app/online-banking.jar", \
            "--spring.config.location=file:/app/config/online-banking.yaml", \
            "--spring.profiles.active=staging,local"]
