FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /workspace

COPY pom.xml .
COPY src ./src

RUN mvn -B clean verify

FROM eclipse-temurin:17-jre

WORKDIR /app

LABEL org.opencontainers.image.title="java-calculator-with-gui"

COPY --from=build /workspace/target/calculator.jar calculator.jar

ENTRYPOINT ["java","-Djava.awt.headless=true","-jar","calculator.jar"]