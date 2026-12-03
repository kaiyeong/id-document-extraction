FROM maven:3.9-eclipse-temurin-8 AS builder
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B clean test package

FROM tomcat:9.0-jdk8-temurin@sha256:f752a515766265220519bc77056d0aa9f263fa3f0471a412a3147c348c612203

RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && rm -rf /usr/local/tomcat/webapps/*

COPY --from=builder /build/target/document-service.war /usr/local/tomcat/webapps/ROOT.war

EXPOSE 8080

HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
    CMD curl -fsS http://localhost:8080/api/v1/health || exit 1

CMD ["catalina.sh", "run"]
