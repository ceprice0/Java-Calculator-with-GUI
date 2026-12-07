FROM eclipse-temurin:17-jre

WORKDIR /app

COPY target/calculator.jar calculator.jar

EXPOSE 8080

ENTRYPOINT ["java","-Djava.awt.headless=true","-jar","calculator.jar"]