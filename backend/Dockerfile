# syntax=docker/dockerfile:1
# alex-mcp-api: Spring Boot (Java 25). Build: docker build -t alex-mcp-api backend/
FROM maven:3.9.16-eclipse-temurin-25-noble AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests \
 && java -Djarmode=tools -jar target/mcp_application-*.jar extract --layers --launcher --destination /app

FROM eclipse-temurin:25.0.5.1_2-jre-noble
# curl: container healthcheck (the Temurin JRE image ships neither curl nor wget).
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
 && groupadd --system --gid 10001 legi && useradd --system --uid 10001 --gid legi legi
WORKDIR /app
# Spring Boot layers, least to most frequently changed.
COPY --from=build /app/dependencies/ ./
COPY --from=build /app/spring-boot-loader/ ./
COPY --from=build /app/snapshot-dependencies/ ./
COPY --from=build /app/application/ ./
USER legi
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8"
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8080/healthz/liveness || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
