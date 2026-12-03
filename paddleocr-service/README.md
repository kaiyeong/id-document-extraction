# PaddleOCR Service

Image recognition microservice for QikRes ID Document Extraction. Performs **image validation, preprocessing, text detection/recognition, bounding boxes, per-line confidence, and simple MRZ candidate flagging** only. All field parsing, MRZ checksums, normalization, and validation live in the Java service.

## Verified Dependency Set (Python 3.10)

- `paddlepaddle==2.6.2`
- `paddleocr==2.8.1` (installed with `--no-deps` so it does not pull GUI `opencv-python`)
- `opencv-python-headless==4.10.0.84` and `opencv-contrib-python-headless==4.10.0.84`
- `numpy==1.26.4` (`numpy<2` required for PaddlePaddle 2.6.2)
- `protobuf==3.20.2`
- `pyclipper==1.3.0.post5` (1.4.0 failed to import on `aarch64` with a `zlib` decompression error)
- `lmdb==3.0.0` (has prebuilt `aarch64` wheel; 1.5.1 requires `patch` to build from source)

## Endpoints

- `GET /health` — Returns `503` (`ready: false`) while the model is initializing, and `200` (`ready: true`) once loaded. Remains open for Docker healthchecks.
- `POST /api/v1/ocr/extract` — Accepts `multipart/form-data` with `file` and optional `X-Request-Id` header. When `PADDLEOCR_API_TOKEN` is set, requires `X-API-Token` matching `PADDLEOCR_API_TOKEN` (constant-time `hmac.compare_digest`; returns `401` `UNAUTHORIZED` on mismatch/missing). Empty `PADDLEOCR_API_TOKEN` disables auth with a startup warning (local dev only).

## Model Caching & Offline Deployment

PaddleOCR models are cached under `PADDLE_HOME` (`/app/models` in Docker, mounted as a persistent volume).

To pre-seed models for an offline / air-gapped environment:

1. Start the container once with internet access so PaddleOCR downloads its `det`, `rec`, and `cls` models into the `paddleocr_models` volume (or copy an existing `.paddleocr/whl` directory into `/app/models/whl`).
2. Set `OFFLINE_MODE=true` in the environment. On startup, `ModelService` verifies `.pdmodel` files exist under `PADDLE_HOME` and initializes without downloading.

## Running Tests

```bash
# Unit tests (mocked PaddleOCR)
pytest -m "not real_model"

# Full suite including real PaddleOCR model test
pytest
```
