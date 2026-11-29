# 1) 빌드
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN ./gradlew dependencies --no-daemon > /dev/null 2>&1 || true
COPY src src
RUN ./gradlew bootJar --no-daemon -x test

# 2) 실행
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/build/libs/*.jar app.jar
# t3.micro(1GB) 에서 Postgres 와 같이 돌리므로 힙 제한
# 1GB VM(1/8 OCPU)용: 힙을 줄여 swap 을 덜 쓰고, SerialGC·C1 만 써서 CPU(steal) 사용과 기동 시간을 줄임.
# 메모리가 모자라면 어설프게 버티지 않고 종료 → restart 정책으로 다시 뜸
ENV JAVA_OPTS="-Xms128m -Xmx256m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
