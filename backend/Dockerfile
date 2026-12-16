# syntax=docker/dockerfile:1

# Stage 1: Build Spring Boot layered JAR
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
RUN mvn -B package -DskipTests
RUN java -Djarmode=tools -jar target/hrms-backend-1.0.0.jar extract --layers --destination /extracted

# Stage 2: Minimal non-root JRE runtime (compatible with Vercel Containers, Render, Cloud Run, Docker Compose)
FROM eclipse-temurin:17-jre-jammy AS runtime

RUN groupadd --system spring && \
    useradd --system --gid spring --shell /bin/false spring

WORKDIR /app

COPY --from=build --chown=spring:spring /extracted/dependencies/ ./
COPY --from=build --chown=spring:spring /extracted/spring-boot-loader/ ./
COPY --from=build --chown=spring:spring /extracted/snapshot-dependencies/ ./
COPY --from=build --chown=spring:spring /extracted/application/ ./

USER spring:spring

ENV JAVA_TOOL_OPTIONS="-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"

EXPOSE 8081

# Spring Boot binds to ${PORT:${SERVER_PORT:8081}} automatically
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
