FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -ntp -DskipTests dependency:go-offline
COPY src/ src/
RUN mvn -B -ntp package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/relay-api-*.jar relay.jar
USER 10001
ENV SERVER_ADDRESS=0.0.0.0
ENTRYPOINT ["java","-jar","relay.jar"]
