# Implementation Status

**Current phase:** Phase 2 complete (awaiting approval for Phase 3)
**Next phase:** Phase 3 (Document interpretation)

## Phase tracker

| Phase | Scope | Status | Build | Tests |
|-------|-------|--------|-------|-------|
| 1 | Python PaddleOCR service | Complete | `docker build` passed (`qikres-paddleocr-service:phase1`, 22.2s) | 23 unit tests passed (0.80s) + 1 real-model test passed (44.10s) |
| 2 | Java 8 service + dev compose | Complete | `mvn -B clean test package` passed (`document-service.war`, 7.6M); Docker Compose build passed | 21 JUnit tests passed (1.843s); Compose E2E extract, health, token auth (401/200), timeout/unavailable, and recovery verified |
| 3 | Document interpretation | Not started | - | - |
| 4 | Gemini Vision | Not started | - | - |
| 5 | Other providers | Not started | - | - |
| 6 | Full Docker deployment | Not started | - | - |

## Completed deliverables
- `paddleocr-service/` FastAPI service (`app.py`, `config.py`, `api/ocr_controller.py`, `services/model_service.py`, `services/image_service.py`, `services/ocr_service.py`, `schemas/ocr_response.py`, `utils/image_validator.py`, `utils/image_preprocessor.py`, `requirements.txt`, `Dockerfile`, `README.md`, `pytest.ini`, `tests/`)
- `document-service/` Java 8 + Spring 3.2.18.RELEASE WAR (`pom.xml`, `web.xml`, `applicationContext.xml`, `dispatcher-servlet.xml`, `application.properties`, `logback.xml`, `Dockerfile`, `README.md`, `controller/`, `service/`, `provider/`, `model/`, `config/`, `exception/`, `util/`, `src/test/`)
- `docker-compose.dev.yml` (`paddleocr` + `document-service` on `qikres-internal` bridge network with health-based `depends_on`; `.env` / `.env.example` / `.gitignore`; port `8000` internal-only, not published to host)

## Configuration decisions
- Spring Framework 3.2.18.RELEASE (last 3.2.x, Java 8 compatible), XML-based config (`applicationContext.xml` for non-web beans, `dispatcher-servlet.xml` for `@Controller` and `@ControllerAdvice`), `CommonsMultipartResolver`.
- Tomcat 9 + Java 8 (`tomcat:9.0-jdk8-temurin@sha256:f752a515766265220519bc77056d0aa9f263fa3f0471a412a3147c348c612203`, `openjdk 1.8.0_514`, `arm64`), WAR deployed as `ROOT.war`.
- Python 3.10 (`python:3.10-slim`), `paddlepaddle==2.6.2`, `paddleocr==2.8.1` (`--no-deps`), `opencv-python-headless==4.10.0.84`, `opencv-contrib-python-headless==4.10.0.84`, `numpy==1.26.4`, `protobuf==3.20.2`, `pyclipper==1.3.0.post5`, `lmdb==3.0.0`, `fastapi==0.115.6`, `uvicorn==0.34.0`.
- PaddleOCR init API: `PaddleOCR(use_angle_cls=True, lang="en", use_gpu=False, show_log=False)` with `paddleocr.paddleocr.BASE_DIR` pointed to `PADDLE_HOME` (`/app/models`).

## Known issues / unresolved compatibility questions
- On `linux/arm64` (`aarch64`), `pyclipper==1.4.0` failed to import (`zlib.error: Error -2 while decompressing data`); pinned `pyclipper==1.3.0.post5`.
- `lmdb==1.5.1` has no `aarch64` wheel and fails to build without `patch`; pinned `lmdb==3.0.0`.
- Optional Phase 1 items (perspective correction, glare warning, dual original+enhanced OCR comparison) were skipped as permitted by `docs/phase1.md` and remain deferred.
- PP-OCRv4 full-page batched recognition can collapse repeated `<` filler characters in MRZ lines and can miss isolated single-character fields like `F`/`M` over security watermarks. Added a configurable second-pass recognition-only refinement (`enable_mrz_crop_refine=True` in [config.py](paddleocr-service/config.py)) on padded, 2x upscaled + CLAHE/sharpened MRZ candidate crops in [ocr_service.py](paddleocr-service/services/ocr_service.py), which preserves `<<` delimiters in both `mrzCandidates` and `textBlocks`. Full MRZ parsing, checksum validation, and fallback to Gemini when fields/checksums are incomplete belong in Java (Phases 3–4).
- In `document-service/Dockerfile`, `mvn dependency:go-offline` was omitted because Spring 3.2.18 POM metadata references unused optional artifacts (`com.caucho:hessian:3.2.1`, `javax.activation:activation:1.0.2`) not required by `mvn clean test package`.
- Field interpretation, MRZ parsing, and normalization are intentionally absent in Phase 2 (`document` field is null/omitted) and will be implemented in Phase 3.

## Open follow-ups
- Phase 2 fix (API token wiring, constant-time comparison, Python `PADDLEOCR_API_TOKEN` enforcement, `.env.example` / `.gitignore`, internal-only port 8000): **Complete & verified** (Java 401/200 `X-API-Token` & `Bearer`, Python 401/200 `X-API-Token`, health open, zero tokens in logs).
- Phase 6: fail-fast when tokens are empty.