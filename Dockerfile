# ---------- stage 1: build with Maven + JDK 21 ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml ./
# Cache Maven dependencies in their own layer so source-only changes rebuild fast
RUN mvn -B -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

# ---------- stage 2: runtime with JRE 21 only ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
ENV TZ=Asia/Shanghai \
    SERVER_PORT=8088 \
    JAVA_OPTS="-Xms256m -Xmx512m"
COPY --from=build /build/target/astock-desk-1.0.0.jar /app/app.jar
EXPOSE 8088
HEALTHCHECK --interval=30s --timeout=5s --start-period=35s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${SERVER_PORT}/api/health" | grep -q '"status":"ok"' || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
