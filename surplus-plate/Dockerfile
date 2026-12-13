FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:21-jre-jammy
RUN useradd --uid 10001 --create-home surplus
WORKDIR /app
COPY --from=build --chown=surplus:surplus /workspace/build/surplus-plate-0.1.0.jar app.jar
USER surplus
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar", "--server"]
