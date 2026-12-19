# builds any service: docker build --build-arg SERVICE=tariff .
# a jar runs on any processor, so it is built once, on the machine's own
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk-alpine AS build
ARG SERVICE
WORKDIR /src
COPY . .
# maven itself comes with one plain download, and the server often says 429 to build machines
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
 for wait in 5 15 30 60 0; do ./mvnw -q -v && exit 0; sleep $wait; done; exit 1
# locked: compose builds all services at once, and maven cannot share an empty cache
RUN --mount=type=cache,target=/root/.m2,sharing=locked ./mvnw -q -B -pl services/$SERVICE -am package -DskipTests \
 && java -Djarmode=tools -jar services/$SERVICE/target/$SERVICE.jar extract --layers --destination /layers \
 && mv /layers/application/$SERVICE.jar /layers/application/app.jar

FROM eclipse-temurin:21-jre-alpine
USER 10001
WORKDIR /app
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
ENTRYPOINT ["java", "-jar", "app.jar"]
