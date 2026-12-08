# Build context = repo root:  docker build -f services/payment-svc/Dockerfile -t finlab/payment-svc:dev .
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY proto ./proto
COPY services/payment-svc/pom.xml ./services/payment-svc/pom.xml
WORKDIR /build/services/payment-svc
RUN --mount=type=cache,target=/root/.m2 mvn -q -B dependency:go-offline || true
COPY services/payment-svc/src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -q -B package -DskipTests

FROM eclipse-temurin:21-jre
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app --no-create-home app
WORKDIR /app
COPY --from=build /build/services/payment-svc/target/app.jar /app/app.jar
USER 10001:10001
EXPOSE 50051 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
