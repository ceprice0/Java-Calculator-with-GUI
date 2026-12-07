FROM eclipse-temurin:17-jre

WORKDIR /app

COPY target/calculator.jar calculator.jar

ENTRYPOINT ["java","-Djava.awt.headless=true","-jar","calculator.jar"]