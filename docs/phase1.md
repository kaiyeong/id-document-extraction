# Phase 1: Python PaddleOCR Service

Work only in `paddleocr-service/`. Do not create Java code. Stop when done and wait for approval.

## Deliverables
```
paddleocr-service/
  app.py  config.py  requirements.txt  Dockerfile  README.md
  api/ocr_controller.py
  services/ocr_service.py  image_service.py  model_service.py
  schemas/ocr_response.py
  utils/image_validator.py  image_preprocessor.py
  tests/
docker-compose.dev.yml   (root; PaddleOCR service only for now, with model volume)
```

## Requirements
1. Verify the dependency set first: Python version, paddlepaddle, paddleocr, numpy, opencv-python-headless. Record what actually installs and imports. If the 2.6.2/2.8.1 baseline fails, pick a tested combination and document why.
2. `POST /api/v1/ocr/extract`: multipart image. Steps: validate MIME and real image content (decode it), enforce max upload size, validate dimensions, decode, correct orientation, preprocess, run PaddleOCR, return structured JSON per the contract in AGENTS.md.
3. `GET /health`: unhealthy/not-ready until the model is initialized. Also expose model readiness status in the body.
4. Model init once at startup via `model_service.py`; inference guarded by a lock/semaphore. Models cached in a persistent volume (`PADDLE_HOME` or equivalent, verified for the pinned version). Support offline use after provisioning. Document how to pre-seed models for offline deployment.
5. MRZ candidates: simple heuristic only (lines of 30, 36 or 44 chars made mostly of A-Z, 0-9 and `<`). Return candidates as raw strings with their boxes. No parsing, no checksums.
6. Structured errors with codes (INVALID_IMAGE, IMAGE_TOO_LARGE, IMAGE_QUALITY_TOO_LOW, OCR_FAILED, INTERNAL_ERROR). No stack traces in responses.
7. Preprocessing (all parameters configurable in `config.py`): orientation correction, brightness/contrast enhancement, denoise, sharpen, resolution validation, blur detection. Avoid aggressive preprocessing.
8. Optional, only after everything above passes: perspective correction, glare warning, running OCR on both original and enhanced images and comparing. If skipped, list under Known Issues.
9. No sensitive content in logs. No image persistence.
9a. **API token:** `POST /api/v1/ocr/extract` requires header `X-API-Token` matching env var `PADDLEOCR_API_TOKEN` (constant-time compare, structured 401 with code `UNAUTHORIZED`). `/health` stays open. If the variable is empty, auth is disabled and a startup warning is logged (dev only). Do not publish port 8000 to the host in compose unless needed for debugging; document it if so.
10. Dockerfile: Python 3.10 slim base (verify), install libgl1, libglib2.0-0, libgomp1, curl, pinned requirements, non-root user if practical. Health check as in the master prompt (curl on :8000/health, start_period 60s, configurable).

## Tests (pytest)
Token enforcement: no token, wrong token, correct token, empty-config behavior, `/health` open. Health endpoint and readiness, valid upload, invalid image, unsupported type, oversize, response schema, preprocessing functions, OCR exception handling, model readiness. Mock PaddleOCR in unit tests; one real-model test marked separately.

## Verification (record actual results)
- Python version and installed versions (`pip freeze`)
- `import paddleocr, cv2` inside the built container
- `docker build` and `docker run` result; time to model ready
- Health reports not-ready then ready
- Real OCR request using a synthetic or authorized sample image (ask the user for one if none exists); show the actual JSON structure with text redacted if it is personal
- Confirm models are not re-downloaded on restart (volume works)
- Test results

## Finish
Update `IMPLEMENTATION_STATUS.md` and root `README.md`. Report: files, dependency versions, Docker result, test results, actual OCR result, known issues. STOP.
