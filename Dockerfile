# syntax=docker/dockerfile:1

# ── 1단계: 빌드 (JDK + Gradle wrapper) ──────────────────────────
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# 의존성 정의만 먼저 복사해 레이어 캐시를 살린다.
# 소스만 바뀌면 의존성 다운로드 단계는 다시 실행되지 않는다.
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon -q > /dev/null

COPY src ./src
# 테스트는 CI의 test 잡에서 따로 돌리므로 이미지 빌드에서는 건너뛴다.
RUN ./gradlew bootJar --no-daemon -x test

# ── 2단계: 실행 (JRE만, 비루트 사용자) ─────────────────────────
FROM eclipse-temurin:25-jre
WORKDIR /app

RUN groupadd --system --gid 10001 yamyam && useradd --system --uid 10001 --gid yamyam --no-create-home yamyam
COPY --from=build --chown=10001:10001 /workspace/build/libs/app.jar app.jar
USER 10001

# 비밀값은 이미지에 굽지 않고 실행할 때 환경변수로 주입한다.
#   YAMYAM_USER_KEY_SALT, YAMYAM_API_ENV, YAMYAM_API_KEYS (application.yml 참고)
ENV YAMYAM_API_ENV=test

EXPOSE 8080
# 컨테이너 메모리 한도에 맞춰 힙 크기를 잡는다. 배포 환경에 맞게 JAVA_OPTS로 바꿀 수 있다
# (예: 메모리 512MB인 Render 무료 서버는 render.yaml에서 힙 비율을 낮추고 가벼운 GC를 쓴다)
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
