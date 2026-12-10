# Stage 1: Build JAR with Maven 3.9 and Eclipse Temurin JDK 21 (Atelier 5)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B clean package -DskipTests

# Stage 2: Minimal non-root JRE 21 runtime
FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

# Install curl for real HTTP /actuator/health checks (Atelier 5 p. 48)
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 appuser

COPY --from=build --chown=10001:10001 /build/target/*.jar /app/app.jar

USER 10001:10001
EXPOSE 8082

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
