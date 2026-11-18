FROM eclipse-temurin:25-jre-noble@sha256:e3b6f7887a50f20d8f07abf279d8a81a5953fb398a9555bd9edd56b9bd15968c

WORKDIR /opt/invitemagic
# Build this jar with Maven verify before building the image.
COPY --chmod=0444 target/invitemagic-0.0.1-SNAPSHOT.jar app.jar
COPY --chmod=0555 docker/healthcheck.sh /usr/local/bin/invitemagic-health
ENV SPRING_PROFILES_ACTIVE=storage-production
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=6s --start-period=90s --retries=3 \
    CMD ["/usr/local/bin/invitemagic-health"]
ENTRYPOINT ["java", "-Djava.awt.headless=true", "-Duser.home=/tmp", "-jar", "/opt/invitemagic/app.jar"]
