# ===== 1. jar를 레이어별로 분리 =====
FROM eclipse-temurin:21-jre-alpine AS extract

WORKDIR /workspace

# jar는 이미지 밖에서 먼저 빌드 (CI는 테스트를 통과한 app-jar 아티팩트, 로컬은 ./gradlew bootJar)
COPY build/libs/*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination layers

# ===== 2. 실행 이미지 =====
FROM eclipse-temurin:21-jre-alpine

# ffmpeg : 썸네일 생성(ffmpeg)·녹화 길이 추출(ffprobe)
# curl : compose healthcheck·재색인 스크립트가 컨테이너 안에서 사용 (alpine 베이스 이미지에는 없음)
RUN apk add --no-cache ffmpeg curl

WORKDIR /app

# 자주 바뀌지 않는 것부터 복사 — 코드만 바뀌면 마지막 application 레이어만 새로 만들어짐
COPY --from=extract /workspace/layers/dependencies/ ./
COPY --from=extract /workspace/layers/spring-boot-loader/ ./
COPY --from=extract /workspace/layers/snapshot-dependencies/ ./
COPY --from=extract /workspace/layers/application/ ./

ENV TZ=Asia/Seoul

EXPOSE 8080

# root로 실행 : mediamtx(root)가 만든 /recordings 하위 파일을 업로드 후 삭제해야 함
ENTRYPOINT ["java", "-jar", "app.jar", "--spring.config.additional-location=optional:file:/app/config/"]
