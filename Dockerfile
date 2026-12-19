# builds any service: docker build --build-arg SERVICE=tariff .
# a jar runs on any processor, so it is built once, on the machine's own
# maven is in the image: the wrapper's download is often refused on build machines
FROM --platform=$BUILDPLATFORM maven:3.10.2-eclipse-temurin-21-alpine AS build
ARG SERVICE
WORKDIR /src
COPY . .
# locked: compose builds all services at once, and maven cannot share an empty cache
RUN --mount=type=cache,target=/root/.m2,sharing=locked mvn -q -B -pl services/$SERVICE -am package -DskipTests \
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
