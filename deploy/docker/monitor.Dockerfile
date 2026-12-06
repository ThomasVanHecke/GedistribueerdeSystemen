FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# root of project
COPY . .
RUN chmod +x gradlew \
 && ./gradlew :visualization:installDist --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/visualization/build/install/visualization /app
ENTRYPOINT ["/app/bin/visualization"]
