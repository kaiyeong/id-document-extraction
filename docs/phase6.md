# Phase 6: Complete Docker Deployment

Prerequisite: Phase 5 approved.

## Deliverables
Root `docker-compose.yml`, deployment scripts, `.env.example`, full documentation set, Postman collection or HTTP examples, final README.

## Requirements
1. Java (Tomcat 9 WAR) and Python containers on an internal network; Java reaches Python at `http://paddleocr:8000`, never localhost.
2. Persistent PaddleOCR model volume. Provisioning step documented for offline use.
3. Health checks (curl, interval 30s, timeout 10s, retries 5, start_period 60s, adjusted by measurement). `depends_on` with `condition: service_healthy`. Java must also tolerate PaddleOCR starting late or restarting (retry and recover).
4. Restart policies, configurable CPU and memory limits, environment-based config. Secrets only via environment or secret files; `.env.example` has placeholders only.
4a. **Token fail-fast:** the final compose must refuse to start (or the app must refuse to boot) when `DOCUMENT_API_TOKEN` or `PADDLEOCR_API_TOKEN` is empty, with a clear message. Use `${VAR:?message}` in compose or an equivalent startup check. `.env.example` has placeholders only; document token rotation. Port 8000 is not published to the host.
5. Documentation: Java API, Python API, provider configuration, Gemini guide, Docker deployment, development setup, testing, troubleshooting, architecture, CPU vs GPU notes.
6. Final README quick start and API examples, now verified.

## End-to-end verification (record actual results)
Build both images, start the stack, health statuses, Java-to-Python networking, real OCR request through the Java API with a passport sample and a MyKad sample (synthetic or authorized), invalid image, PaddleOCR stopped then restarted, timeout, Gemini fallback (mocked unless a key is supplied), temp file cleanup, no PII in logs (grep the logs to prove it).

## Finish
Update `IMPLEMENTATION_STATUS.md` and README with actual final results and remaining issues. Report and STOP.
