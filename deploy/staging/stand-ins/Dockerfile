FROM eclipse-temurin:17.0.21.1_2-jre-noble

RUN groupadd --system --gid 10002 standins \
 && useradd --system --uid 10002 --gid standins --home-dir /app standins \
 && mkdir -p /app && chown standins:standins /app

COPY --chown=standins:standins online-banking-stand-ins.jar /app/online-banking-stand-ins.jar

USER standins
WORKDIR /app
ENV TZ=Africa/Harare \
    JAVA_TOOL_OPTIONS="-Duser.timezone=Africa/Harare -XX:MaxRAMPercentage=60"

ENTRYPOINT ["java", "-jar", "/app/online-banking-stand-ins.jar"]
