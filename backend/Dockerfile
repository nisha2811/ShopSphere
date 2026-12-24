
# ==========================================
# BUILD STAGE
# ==========================================
FROM maven:3.9.11-eclipse-temurin-21 AS build

WORKDIR /app

# Copy Maven configuration first
COPY pom.xml .

# Copy source code
COPY src ./src

# Retry Maven downloads if Maven Central is temporarily unavailable
RUN for attempt in 1 2 3 4 5; do \
      mvn -B -ntp -Dmaven.wagon.http.retryHandler.count=5 clean package -DskipTests \
      && break; \
      if [ "$attempt" -eq 5 ]; then exit 1; fi; \
      echo "Maven download failed. Retrying in 15 seconds..."; \
      sleep 15; \
    done

# ==========================================
# RUNTIME STAGE
# ==========================================
FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

EXPOSE 8088

ENTRYPOINT ["java", "-jar", "app.jar"]
