FROM debian:bookworm-slim

# GStreamer 런타임 + RTSP 요소(rtspsrc/rtspclientsink) + 입력 Opus 디코드 + 출력 AAC 인코드
# - plugins-base: audiomixer, audioconvert, audioresample, opusdec (진행자 WHIP 원본은 Opus)
# - plugins-good: rtspsrc, RTP 관련 요소 (rtpmp4gpay: AAC를 RTP MPEG4-GENERIC으로 payload)
# - gstreamer1.0-libav: avenc_aac (FFmpeg 내장 AAC-LC 인코더). 메인 path 출력 코덱.
#   iOS AVPlayer가 HLS에서 Opus를 지원하지 않아 라이브 HLS·다시보기 녹화를 AAC로 맞춘다
# - gstreamer1.0-rtsp: rtspclientsink (믹스 결과를 MediaMTX로 되돌려 넣는 publish 요소)
RUN apt-get update && apt-get install -y --no-install-recommends \
        python3 \
        gstreamer1.0-tools \
        gstreamer1.0-plugins-base \
        gstreamer1.0-plugins-good \
        gstreamer1.0-plugins-bad \
        gstreamer1.0-libav \
        gstreamer1.0-rtsp \
    && rm -rf /var/lib/apt/lists/*

COPY mixer.py /app/mixer.py

# -u: 컨테이너 로그로 즉시 flush
CMD ["python3", "-u", "/app/mixer.py"]
