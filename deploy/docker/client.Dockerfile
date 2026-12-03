FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# root of project
COPY . .
RUN chmod +x gradlew \
 && ./gradlew :client:installDist --no-daemon

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/client/build/install/client /app
COPY deploy/docker/client-entrypoint.sh /app/client-entrypoint.sh
RUN chmod +x /app/client-entrypoint.sh
ENTRYPOINT ["/app/client-entrypoint.sh"]
