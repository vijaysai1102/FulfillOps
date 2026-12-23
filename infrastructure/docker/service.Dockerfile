# syntax=docker/dockerfile:1.7
# One build stage compiles every module. Docker caches it, so the six images share a single Maven build.
FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY platform-common platform-common
COPY api-gateway api-gateway
COPY identity-service identity-service
COPY catalog-service catalog-service
COPY inventory-service inventory-service
COPY order-service order-service
COPY fulfillment-service fulfillment-service
COPY e2e-tests/pom.xml e2e-tests/pom.xml
RUN --mount=type=cache,target=/root/.m2 \
    sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -ntp -DskipTests package

FROM eclipse-temurin:17-jre-jammy AS runtime
ARG SERVICE
RUN useradd --system --uid 10001 fulfillops
WORKDIR /app
COPY --from=build /workspace/${SERVICE}/target/${SERVICE}.jar app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
