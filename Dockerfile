FROM eclipse-temurin:21-jre

USER root
# curl : compose healthcheck·재색인 스크립트가 컨테이너 안에서 사용 (베이스 이미지에도 있지만 의존성 명시)
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg curl && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY build/libs/*.jar app.jar

ENV TZ=Asia/Seoul

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar", "--spring.config.additional-location=optional:file:/app/config/"]