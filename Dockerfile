FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 itinerary
COPY --from=build /src/target/itinerary-*.jar app.jar
USER itinerary
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
