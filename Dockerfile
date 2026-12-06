FROM amazoncorretto:17-alpine-jdk AS runtime
RUN apk add --no-cache binutils && jlink --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.management \
    --strip-debug --no-header-files --no-man-pages --compress=2 --output /jre

FROM alpine:3.23
RUN apk add --no-cache libstdc++ zlib
COPY --from=runtime /jre /opt/jre
COPY target/tone-1.0.jar /app/tone.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["/opt/jre/bin/java","-XX:MaxRAMPercentage=65","-jar","/app/tone.jar"]
