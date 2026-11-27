# ---- сборка ----
FROM eclipse-temurin:17-jdk-alpine AS build
WORKDIR /src

COPY gradle/ gradle/
COPY gradlew build.gradle settings.gradle ./
RUN chmod +x gradlew
# прогреваем кэш зависимостей отдельным слоем
RUN ./gradlew --no-daemon --quiet dependencies > /dev/null 2>&1 || true

COPY src/ src/
RUN ./gradlew --no-daemon bootJar -x test

# ---- запуск ----
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

RUN addgroup -S bot && adduser -S bot -G bot
COPY --from=build /src/build/libs/*-SNAPSHOT.jar app.jar
RUN mkdir -p /app/data && chown -R bot:bot /app
USER bot

ENV JAVA_OPTS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
