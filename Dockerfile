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
RUN mvn -B -q dependency:go-offline

COPY src ./src
COPY --from=frontend-build /frontend/dist ./src/main/resources/static

RUN mvn -B -q package -DskipTests

# Stage 3: Run application
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN useradd --system app
COPY --from=backend-build /src/target/tomato-live.jar app.jar

USER app
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]