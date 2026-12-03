# Phase 2: Java 8 Document Service (skeleton + PaddleOCR integration)

Prerequisite: Phase 1 approved. Work in `document-service/`.

## Deliverables
Maven project (`<packaging>war</packaging>`, Spring 3.2.18.RELEASE, javax.servlet provided scope, Jackson, HttpClient or RestTemplate, JUnit, Mockito), `web.xml` (DispatcherServlet on `/`), Spring XML config (component-scan, annotation-config, mvc annotation-driven, multipart resolver), `application.properties`, Dockerfile, README, tests.

## Requirements
1. Verify `java -version` is 1.8 and Maven builds. Spring 3.2.18 on Java 8: confirm component scanning works at runtime.
2. Endpoints: `POST /api/v1/documents/extract`, `GET /api/v1/health`, `GET /api/v1/providers`, `GET /api/v1/providers/{providerName}/health`.
3. `DocumentExtractionProvider` interface and `PaddleOcrProvider` calling the Python service (`paddleocr.url`, connect and read timeouts from properties, retry on connect failure, clear PROVIDER_UNAVAILABLE / PROVIDER_TIMEOUT mapping).
4. `ProviderRouter` with configurable primary provider (fallback logic comes in Phase 4).
5. Image validation in Java (size, type, real image content). Request ID generation and tracking. Error model with the standard codes and consistent JSON.
6. API token validation for callers (`DOCUMENT_API_TOKEN` from environment; `X-API-Token` or `Authorization: Bearer`; constant-time compare via `MessageDigest.isEqual`; code `UNAUTHORIZED`). `/api/v1/health` stays open. Java sends `PADDLEOCR_API_TOKEN` to Python as `X-API-Token`.
6a. **Compose wiring:** `docker-compose.dev.yml` must pass `DOCUMENT_API_TOKEN` to the Java service and `PADDLEOCR_API_TOKEN` to BOTH services, read from a git-ignored `.env` (provide `.env.example` with placeholders only). Add `.env` to `.gitignore`.
6b. The `documentType` and `issuingCountry` request parameters are pass-through hints only in this phase. Do not implement document detection (that is Phase 3).
7. Health endpoint distinguishes application readiness from downstream provider health; an unavailable PaddleOCR must not make the Java app report itself dead.
8. In this phase the response may contain raw text blocks mapped into `ProviderExtractionResult`; field interpretation arrives in Phase 3. Do not fake parsed fields.
9. Temp file handling with cleanup in `finally`; storage disabled by default.
10. Dockerfile: pinned, verified Tomcat 9 + JDK 8 image, curl installed, `COPY target/document-service.war /usr/local/tomcat/webapps/ROOT.war`.
11. Create/extend `docker-compose.dev.yml` so Java and Python run together on an internal network with health-based `depends_on`, using `http://paddleocr:8000`. This is the dev compose; the final one is Phase 6.

## Tests
Auth: no token, wrong token, correct `X-API-Token`, correct Bearer, empty-config dev mode, `/api/v1/health` open. ProviderRouter, PaddleOcrProvider (mock HTTP server), controller tests, error handling, image validator. Integration test: Java container to Python container.

## Verification (record actual results)
With tokens set in `.env`: no token returns 401, wrong token returns 401, correct token returns 200, Java-to-Python call succeeds using the internal token, and calling Python directly without its token returns 401. Maven build and WAR produced; deployed to Tomcat 9 as ROOT; `curl localhost:8080/api/v1/health`; real extract request end to end through Python; Python down means PROVIDER_UNAVAILABLE and recovery when it returns; timeout behavior.

## Finish
Update status files and README. Report and STOP.
