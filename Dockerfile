# Stage 1: Build React frontend
FROM node:22-alpine AS frontend-build
WORKDIR /frontend

COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci

COPY frontend/ ./
ENV VITE_API_BASE_URL=
RUN npm run build

# Stage 2: Build Spring Boot backend
FROM maven:3.9-eclipse-temurin-21 AS backend-build
WORKDIR /src

COPY pom.xml .
COPY .mvn/settings.xml .mvn/settings.xml
RUN attempt=1; \
    while ! mvn --settings .mvn/settings.xml -B -q dependency:go-offline; do \
      if [ "$attempt" -ge 5 ]; then exit 1; fi; \
      delay=$((attempt * 10)); \
      echo "Maven dependency resolution failed; retrying in ${delay}s"; \
      sleep "$delay"; \
      attempt=$((attempt + 1)); \
    done

COPY src ./src
COPY --from=frontend-build /frontend/dist ./src/main/resources/static

RUN attempt=1; \
    while ! mvn --settings .mvn/settings.xml -B -q package -DskipTests; do \
      if [ "$attempt" -ge 5 ]; then exit 1; fi; \
      delay=$((attempt * 10)); \
      echo "Maven package failed; retrying in ${delay}s"; \
      sleep "$delay"; \
      attempt=$((attempt + 1)); \
    done

# Stage 3: Run application
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN useradd --system app
COPY --from=backend-build /src/target/tomato-live.jar app.jar

USER app
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]