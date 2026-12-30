# syntax=docker/dockerfile:1

# The build runs once on the architecture of the build machine, the jars work everywhere.
# The tests run beforehand in the workflow, not here.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY ubl2cii-adapter ubl2cii-adapter
COPY app app
RUN --mount=type=cache,target=/root/.m2 sh ./mvnw -B -q package -DskipTests

FROM eclipse-temurin:21-jre
LABEL org.opencontainers.image.title="ZUGFeRD-Konverter" \
      org.opencontainers.image.description="Wandelt XML-Rechnungen (XRechnung, Factur-X, ZUGFeRD) in ZUGFeRD-PDFs um" \
      org.opencontainers.image.licenses="Apache-2.0"

# Writable for every user ID, because the ID is only set at startup via "user:".
# /data/input is deliberately not created: the input folder is only active if it is mounted.
RUN mkdir -p /data/output && chmod 0777 /data/output

COPY --from=build /src/ubl2cii-adapter/target/dist /app/ubl2cii
COPY --from=build /src/app/target/dist /app/lib

# LC_ALL: without UTF-8, Java cannot create file names with umlauts
ENV LC_ALL=C.UTF-8 \
    OUTPUT_DIR=/data/output \
    INPUT_DIR=/data/input \
    UBL2CII_DIR=/app/ubl2cii \
    PORT=8080 \
    MAX_UPLOAD_MB=20 \
    TIMEOUT_SECONDS=120 \
    APP_LANGUAGE=de \
    TENANTS="" \
    TZ=Europe/Berlin

USER 1000:1000
WORKDIR /tmp
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=30s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/$PORT && printf 'GET /health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && head -n 1 <&3 | grep -q ' 200 '"]

# The server needs little memory, the worker process gets 55 % (see WorkerClient)
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=20", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError", "-XX:-UsePerfData", "-Dstdout.encoding=UTF-8", "-cp", "/app/lib/*", "de.zugferdkonverter.App"]
