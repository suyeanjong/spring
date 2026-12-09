# ---- 1단계: 빌드 ----
# 빌드 도구(JDK, Gradle 캐시)는 최종 이미지에 넣지 않는다 → 멀티 스테이지 빌드
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
# 의존성만 먼저 받아 두면, 소스만 바뀐 빌드에서는 이 레이어가 캐시되어 빨라진다
RUN ./gradlew dependencies --no-daemon > /dev/null 2>&1 || true
COPY src src
RUN ./gradlew bootJar --no-daemon -x test \
 && java -Djarmode=tools -jar build/libs/*.jar extract --layers --launcher --destination extracted

# ---- 2단계: 실행 ----
FROM eclipse-temurin:21-jre
WORKDIR /app
# root 가 아닌 사용자로 실행 (컨테이너 탈출 시 피해 최소화)
RUN groupadd --system app && useradd --system --gid app app
# 자주 바뀌지 않는 레이어(외부 의존성)부터 복사 → 코드 변경 시 마지막 레이어만 새로 받는다
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./
USER app
EXPOSE 8080
# 컨테이너 메모리 한도의 75% 를 힙으로 (JVM 이 cgroup 한도를 인식)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
