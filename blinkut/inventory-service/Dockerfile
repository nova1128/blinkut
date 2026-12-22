FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY inventory-service inventory-service
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:21-jre
COPY --from=build /app/inventory-service/target/inventory-service-0.1.0.jar /app.jar
ENTRYPOINT ["java","-jar","/app.jar"]
