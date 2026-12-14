FROM maven:3.9.11-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY . .
RUN mvn -B -ntp -DskipTests package

FROM alpine:3.22 AS git-config
RUN apk add --no-cache git
COPY config/ /config-repo/
RUN git -C /config-repo init --initial-branch=main \
    && git -C /config-repo add . \
    && git -C /config-repo -c user.name="PRKSP" -c user.email="practice8@example.invalid" commit -m "Initial development configuration"

FROM eclipse-temurin:17-jre-alpine AS app
ARG SERVICE
WORKDIR /app
COPY --from=build /workspace/${SERVICE}/target/app.jar app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "app.jar"]

FROM app AS config-app
COPY --from=git-config --chown=10001:10001 /config-repo/ /config-repo/
