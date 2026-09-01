FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q clean package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S marketpulse && adduser -S marketpulse -G marketpulse
COPY --from=build /workspace/target/marketpulse-backend-*.jar /app/marketpulse.jar

USER marketpulse
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/marketpulse.jar"]
