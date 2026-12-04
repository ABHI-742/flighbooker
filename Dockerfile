# Build stage: Maven image, so the build does not depend on the wrapper script's line endings.
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
RUN mvn -B -q package -DskipTests

# Run stage: JRE only, as a non-root user.
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --home /app app && mkdir -p /data/itineraries && chown app /data/itineraries
COPY --from=build /src/target/*.jar app.jar
USER app
ENV ITINERARY_DIR=/data/itineraries
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
