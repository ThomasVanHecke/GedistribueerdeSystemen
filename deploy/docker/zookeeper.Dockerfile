FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# root of project
COPY . .
RUN chmod +x gradlew \
 && ./gradlew :zookeeper:installDist --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/zookeeper/build/install/zookeeper /app
ENTRYPOINT ["/app/bin/zookeeper"]
