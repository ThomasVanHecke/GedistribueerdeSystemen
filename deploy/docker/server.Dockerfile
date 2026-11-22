FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# root of project
COPY . .
RUN chmod +x gradlew \
 && ./gradlew :server:installDist --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/server/build/install/server /app
ENTRYPOINT ["/app/bin/server"]
