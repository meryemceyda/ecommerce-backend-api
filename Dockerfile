FROM eclipse-temurin:17-jdk-jammy AS build
WORKDIR /build

COPY --chmod=0755 mvnw ./mvnw
COPY .mvn/ .mvn/
COPY pom.xml ./
# Reuse the wrapper distribution and Maven dependencies across source changes.

COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2,sharing=locked ./mvnw -B -Dmaven.test.skip=true package \
    && cp target/ecommerce-*.jar /application.jar

FROM eclipse-temurin:17-jre-alpine
# Apply available security updates from the Alpine main repository.
RUN sed -n '/\/main$/s|dl-cdn.alpinelinux.org|alpine.global.ssl.fastly.net|p' /etc/apk/repositories > /tmp/apk-repositories \
    && test -s /tmp/apk-repositories \
    && apk --repositories-file /tmp/apk-repositories upgrade --no-cache \
    && rm /tmp/apk-repositories \
    && addgroup -S -g 10001 app && adduser -S -D -H -u 10001 -G app app
WORKDIR /app
COPY --from=build --chown=10001:10001 /application.jar /app/application.jar
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=5 \
    CMD ["wget", "-q", "-T", "4", "-O", "/dev/null", "http://127.0.0.1:8080/actuator/health"]
ENTRYPOINT ["java", "-jar", "/app/application.jar"]
