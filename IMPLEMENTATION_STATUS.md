# Implementation Status

**Current phase:** Phase 3 and Phase 3b complete, approved 2026-12-29 (do not start Phase 4 until instructed)
**Next phase:** Phase 4 (Gemini Vision)
**Last test run:** 2026-12-30 — Java: **112 JUnit tests in 14 classes** (`0` failures, `0` errors); Python: **38 pytest passed** (including `real_model`, `47.09s`, `0` failed, `0` skipped, `0` deselected)

## Phase tracker

| Phase | Scope | Status | Build | Tests |
|-------|-------|--------|-------|-------|
| 1 | Python PaddleOCR service | Complete | `docker build` passed (`qikres-paddleocr-service:phase1`, 22.2s) | 24 unit tests passed (0.75s) + 1 real-model test passed (44.10s) |
| 2 | Java 8 service + dev compose | Complete | `mvn -B clean test package` passed (`document-service.war`, 7.6M); Docker Compose build passed | 21 JUnit tests passed (1.843s); Compose E2E extract, health, token auth (401/200), timeout/unavailable, and recovery verified |
| 3 | Document interpretation | complete, approved 2026-12-29 | `mvn -B clean test package` passed (13 test classes); Docker Compose rebuilt | 2026-12-30: **106 JUnit tests in 13 classes** (`0` fail); **38 pytest passed** (including `real_model`, `10.77s`); `run_holdout.py`: OK 13 / WEAK 4 / FAIL 0; `run_mykad.py`: OK 18 / WEAK 6 / FAIL 0 |
| 3b | SGP NRIC, PHL PhilSys & header fallback | complete, approved 2026-12-29 | `mvn -B clean test package` passed (13 test classes); Docker Compose rebuilt | 2026-12-30: **106 JUnit tests in 13 classes** (`0` fail); **38 pytest passed** (including `real_model`, `10.77s`) |
| 3c | Guest action (`guestAction`, `fieldsToCheck`) | Complete, awaiting approval | `mvn -B clean test package` passed (14 test classes); Docker Compose rebuilt | 2026-12-30: **112 JUnit tests in 14 classes** (`0` fail); **38 pytest passed** (including `real_model`, `47.09s`); `run_holdout.py`: OK 13 / WEAK 4 / FAIL 0; `run_mykad.py`: OK 18 / WEAK 6 / FAIL 0 |
| 4 | Gemini Vision | Not started | - | - |
| 5 | Other providers | Not started | - | - |
| 6 | Full Docker deployment | Not started | - | - |

## Completed deliverables
- `paddleocr-service/` FastAPI service (`app.py`, `config.py`, `api/ocr_controller.py`, `services/model_service.py`, `services/image_service.py`, `services/ocr_service.py`, `schemas/ocr_response.py`, `utils/image_validator.py`, `utils/image_preprocessor.py`, `requirements.txt`, `Dockerfile`, `README.md`, `pytest.ini`, `tests/`)
- `document-service/` Java 8 + Spring 3.2.18.RELEASE WAR (`pom.xml`, `web.xml`, `applicationContext.xml`, `dispatcher-servlet.xml`, `application.properties`, `logback.xml`, `Dockerfile`, `README.md`, `controller/`, `service/`, `provider/`, `model/`, `config/`, `exception/`, `util/`, `src/test/`)
- `document-service/` Phase 3 interpretation pipeline: `DocumentClassifier`, `DocumentProfile` (`PassportProfile`, `MyKadProfile`, `NricProfile` stub, `KtpProfile` stub), `MrzParser` (TD3/TD1/TD2 + check digits + OCR char correction), `PassportParser`, `NationalIdParser`, normalizers (`DateNormalizer`, `NationalityNormalizer`, `NameNormalizer`, `DocumentNumberNormalizer`), `ProviderReconciliationService`, `ConfidenceEvaluationService`, `DocumentValidationService`, `DocumentInterpretationService`
- `docker-compose.dev.yml` (`paddleocr` + `document-service` on `qikres-internal` bridge network with health-based `depends_on`; `.env` / `.env.example` / `.gitignore`; port `8000` internal-only, not published to host; `PYTHONFAULTHANDLER=1`, `MAX_INFERENCE_DIMENSION=1600`, `shm_size: "512m"`, `mem_limit: "3g"`)
- `document-service/` Phase 3b profiles: `NricProfile` (`SGP_NRIC`: check-letter validation S/T/F/G, M unvalidated, O/0 & I/1 warning, data minimisation skipping race/country-of-birth, `NATIONALITY_NOT_DETERMINED`), `PhilSysProfile` (`PHL_PHILSYS`: 16-digit dashed format check, merged month-name dates, light address normalization, `NATIONALITY_NOT_DETERMINED`), `DocumentClassifier` identity-card header fallback returning `UNSUPPORTED_DOCUMENT`

## Configuration decisions
- Spring Framework 3.2.18.RELEASE (last 3.2.x, Java 8 compatible), XML-based config (`applicationContext.xml` for non-web beans, `dispatcher-servlet.xml` for `@Controller` and `@ControllerAdvice`), `CommonsMultipartResolver`.
- Tomcat 9 + Java 8 (`tomcat:9.0-jdk8-temurin@sha256:f752a515766265220519bc77056d0aa9f263fa3f0471a412a3147c348c612203`, `openjdk 1.8.0_514`, `arm64`), WAR deployed as `ROOT.war`.
- Python 3.10 (`python:3.10-slim`), `paddlepaddle==2.6.2`, `paddleocr==2.8.1` (`--no-deps`), `opencv-python-headless==4.10.0.84`, `opencv-contrib-python-headless==4.10.0.84`, `numpy==1.26.4`, `protobuf==3.20.2`, `pyclipper==1.3.0.post5`, `lmdb==3.0.0`, `fastapi==0.115.6`, `uvicorn==0.34.0`.
- PaddleOCR init API: `PaddleOCR(use_angle_cls=True, lang="en", use_gpu=False, show_log=False, rec_batch_num=1)` with `paddleocr.paddleocr.BASE_DIR` pointed to `PADDLE_HOME` (`/app/models`). `rec_batch_num=1` caps batched recognition spikes; measured OCR memory peak is about **1.5 GiB** (replacing the earlier 1.8 GiB assumption).

## Known issues / unresolved compatibility questions
- On `linux/arm64` (`aarch64`), `pyclipper==1.4.0` failed to import (`zlib.error: Error -2 while decompressing data`); pinned `pyclipper==1.3.0.post5`.
- `lmdb==1.5.1` has no `aarch64` wheel and fails to build without `patch`; pinned `lmdb==3.0.0`.
- Optional Phase 1 items (perspective correction, glare warning, dual original+enhanced OCR comparison) were skipped as permitted by `docs/phase1.md` and remain deferred.
- PP-OCRv4 full-page batched recognition can collapse repeated `<` filler characters in MRZ lines and can miss isolated single-character fields like `F`/`M` over security watermarks. Added a configurable second-pass recognition-only refinement (`enable_mrz_crop_refine=True` in [config.py](paddleocr-service/config.py)) on padded, 2x upscaled + CLAHE/sharpened MRZ candidate crops in [ocr_service.py](paddleocr-service/services/ocr_service.py), which preserves `<<` delimiters in both `mrzCandidates` and `textBlocks`. Full MRZ parsing, checksum validation, and fallback to Gemini when fields/checksums are incomplete belong in Java (Phases 3–4).
- In `document-service/Dockerfile`, `mvn dependency:go-offline` was omitted because Spring 3.2.18 POM metadata references unused optional artifacts (`com.caucho:hessian:3.2.1`, `javax.activation:activation:1.0.2`) not required by `mvn clean test package`.
- `IDN_KTP` is a documented classification stub (`isSupported=false`, returning `UNSUPPORTED_DOCUMENT` when matched). Unmatched recognizable identity-card headers also return `UNSUPPORTED_DOCUMENT`.
- **Unexplained silent crash (Task 12):** Prior to adding diagnostics, `qikres-paddleocr-dev` once died silently (`Restarts=1`, no traceback, `OOMKilled` unavailable after restart) while processing a 750x380 image. Did **not** reproduce in the soak test (30 sequential + 5 parallel + 7 varied widths, `RestartCount=0`). Diagnostics added (`PYTHONFAULTHANDLER=1`, request-received log with dimensions/bytes/start+end RSS, `shm_size: "512m"`, `mem_limit: "3g"`).
- `DocumentExtractionResponse` keeps `mrz`/`confidence`/`validation`/`provider` inside `document` (`NormalizedDocument`) per `AGENTS.md`, while `provider` also appears at the top-level response envelope. Discrepancies use the generic `{field, sources: [{name, value}], selectedSource, selectedValue}` shape across passports and MyKad.

## Known limitations
- `issueDate` is not reliably extracted from passports even when printed (OCR label variants/misreads miss the exact label matcher in `PassportParser`).
- On some passport layouts (e.g., the Austrian specimen), surname, nationality, and sex are not corroborated by the visual zone and rely on the MRZ alone.
- Philippine PhilSys addresses can contain merged words because PaddleOCR drops spaces and the service applies only light punctuation spacing without guessing word breaks.
- Singapore NRIC and Philippine PhilSys cards always return `REVIEW_REQUIRED` (`NATIONALITY_NOT_DETERMINED`) because neither card prints a labelled nationality field.
- Chinese-script names (e.g., on Singapore NRIC) are not read because the pinned PaddleOCR model is Latin-only.
- One unexplained silent `qikres-paddleocr-dev` container restart was observed (`RestartCount=1`, `OOMKilled=false`, no traceback); it did not reproduce in the soak test (30 sequential + 5 parallel + 7 varied widths).
- OCR inference is serialized by a single lock (~1.8 s per request), so roughly 8 simultaneous requests can hit the 15 s timeout budget.
- Visual-zone-only fields (such as a passport `middleName` present only in the visual zone while the MRZ has only `firstName`) are not merged in when the MRZ already supplies the given-names field; only fields completely absent from the MRZ (and `issueDate`/`address`) are taken from the visual zone.
- Tilted MRZ lines may lose `<<` delimiters and go to review (`REVIEW_REQUIRED`).
- Passports go to review (`NAME_NOT_CONFIRMED`) when the printed surname is not read next to its label, even if the surname appears elsewhere in the OCR text.
- Memory usage for extremely wide text lines (with `rec_batch_num=1`) has not been tested.

## Open follow-ups
- Phase 2 fix (API token wiring, constant-time comparison, Python `PADDLEOCR_API_TOKEN` enforcement, `.env.example` / `.gitignore`, internal-only port 8000): **Complete & verified** (Java 401/200 `X-API-Token` & `Bearer`, Python 401/200 `X-API-Token`, health open, zero tokens in logs).
- Phase 6: fail-fast when tokens are empty.