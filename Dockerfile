FROM maven:3.9-eclipse-temurin-21 AS build
ARG SERVICE
WORKDIR /app
COPY . .
RUN mvn -B -q -pl ${SERVICE} -am package -DskipTests && cp ${SERVICE}/target/*.jar /app.jar

FROM eclipse-temurin:21-jre
COPY --from=build /app.jar /app.jar
ENTRYPOINT ["java","-jar","/app.jar"]
