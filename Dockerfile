# builds any service: docker build --build-arg SERVICE=tariff .
FROM eclipse-temurin:21-jdk-alpine AS build
ARG SERVICE
WORKDIR /src
COPY . .
# locked: compose builds all services at once, and maven cannot share an empty cache
RUN --mount=type=cache,target=/root/.m2,sharing=locked ./mvnw -q -B -pl services/$SERVICE -am package -DskipTests \
 && java -Djarmode=tools -jar services/$SERVICE/target/$SERVICE.jar extract --layers --destination /layers \
 && mv /layers/application/$SERVICE.jar /layers/application/app.jar

FROM eclipse-temurin:21-jre-alpine
RUN adduser -D -u 10001 app
USER 10001
WORKDIR /app
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-jar", "app.jar"]
