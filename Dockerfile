FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /build
COPY .mvn/wrapper/maven-wrapper.properties .mvn/wrapper/
COPY --chmod=0755 mvnw ./
COPY pom.xml ./
COPY src/ src/
RUN ./mvnw -B -ntp clean verify

FROM eclipse-temurin:21-jre-jammy
ENV SPRING_PROFILES_ACTIVE=production
WORKDIR /app
COPY --from=build /build/target/fantasybaseball-*.jar /app/app.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
