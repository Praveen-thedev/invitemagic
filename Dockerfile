FROM eclipse-temurin:25-jre-noble@sha256:e3b6f7887a50f20d8f07abf279d8a81a5953fb398a9555bd9edd56b9bd15968c

WORKDIR /opt/invitemagic
# Use the base distribution's security-maintained FFmpeg build with libx264.
# Supply a recorded Ubuntu package revision when reproducing a reviewed release.
ARG FFMPEG_VERSION
RUN apt-get update \
    && apt-get install -y --no-install-recommends "ffmpeg${FFMPEG_VERSION:+=$FFMPEG_VERSION}" \
    && rm -rf /var/lib/apt/lists/*
# Build this jar with Maven verify before building the image.
COPY --chmod=0444 target/invitemagic-0.0.1-SNAPSHOT.jar app.jar
COPY --chmod=0555 docker/healthcheck.sh /usr/local/bin/invitemagic-health
ENV SPRING_PROFILES_ACTIVE=storage-production
ENV APP_VIDEO_FFMPEG=/usr/bin/ffmpeg APP_VIDEO_FFPROBE=/usr/bin/ffprobe
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=6s --start-period=90s --retries=3 \
    CMD ["/usr/local/bin/invitemagic-health"]
ENTRYPOINT ["java", "-Djava.awt.headless=true", "-Duser.home=/tmp", "-jar", "/opt/invitemagic/app.jar"]
