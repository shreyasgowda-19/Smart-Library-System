# Stage 1: Build the Spring Boot executable JAR using Java 21 and Maven
FROM maven:3.9.9-eclipse-temurin-21 AS builder
WORKDIR /app

COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package \
    && cp "$(ls target/*.jar | grep -v '\.original$' | head -n 1)" /app/app.jar

# Stage 2: Minimal Java 21 runtime image for Render
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

RUN addgroup --system app && adduser --system --ingroup app app
COPY --from=builder --chown=app:app /app/app.jar /app/app.jar

USER app
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java -XX:MaxRAMPercentage=75.0 -Djava.security.egd=file:/dev/urandom -jar /app/app.jar"]
