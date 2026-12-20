# Dịch vụ Hộp thư. Build hai tầng: JDK biên dịch, JRE chỉ chạy.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw --batch-mode --no-transfer-progress -q dependency:go-offline
COPY src src
RUN ./mvnw --batch-mode --no-transfer-progress -q -DskipTests package \
    && mv target/hub-*.jar /src/app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10002 --no-create-home hub
WORKDIR /app
COPY --from=build /src/app.jar /app/app.jar
USER hub
EXPOSE 8080
# VPS 2 GB RAM dùng chung với adh: heap tối đa 128 MB, bộ dọn rác nối tiếp (ít RAM nhất).
# Con số RAM thật chưa đo; mem_limit của container đặt 256m ở compose.
ENV LC_ALL=C.UTF-8
ENV JAVA_TOOL_OPTIONS="-Xms32m -Xmx128m -XX:+UseSerialGC -XX:MaxMetaspaceSize=96m -Xss512k -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
