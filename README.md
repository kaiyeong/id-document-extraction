# QikRes ID Document Extraction

A provider-independent microservice system that receives an identity document image, recognizes its contents, extracts and normalizes the identity fields, validates them, and returns standardized JSON to QikRes.

> **Status:** Phase 2 (Java 8 service + dev compose) complete and verified. Field interpretation (Phase 3) not started yet. See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) for current progress.

## What this system does

- Accepts a document image (passport, MyKad, NRIC, KTP, other ID cards).
- Runs OCR through a configurable provider chain.
- Parses MRZ, normalizes fields, validates, and reconciles conflicting results.
- Returns one consistent JSON format, regardless of which provider was used.

## What this system does NOT do

Hotel business logic stays in QikRes: reservation matching, guest identification, duplicate detection, guest profiles, PMS integration, registration and check-in.

## Architecture

```
QikRes Pre-Check-In
        | HTTPS REST
        v
Java 8 Document Extraction Service (Spring 3.2.18 MVC, Tomcat 9, WAR)
  Provider router, MRZ/passport parsing, normalization,
  validation, reconciliation, standardized JSON
        |                          |
        v                          v
Python PaddleOCR Service     External providers
(FastAPI, image recognition  (Gemini Vision, Google Document AI,
 only)                        Azure, AWS Textract, commercial ID)
```

### Responsibility split

| Component | Responsibility |
|-----------|----------------|
| Python | Image preprocessing, text detection and recognition, bounding boxes, OCR confidence, MRZ *candidate* regions |
| Java | Provider routing, Gemini integration, MRZ parsing and checksums, normalization, validation, confidence, reconciliation |
| QikRes | All hotel business operations |

## Repository layout

```
id-document-extraction/
  README.md
  IMPLEMENTATION_STATUS.md
  docker-compose.yml          (Phase 6)
  paddleocr-service/          (Phase 1)
  document-service/           (Phase 2+)
```

## Quick start

_To be completed in Phase 6, once docker-compose is built and tested._

Planned health checks:

- Python: `http://localhost:8000/health`
- Java: `http://localhost:8080/api/v1/health`

## API summary

Main endpoint (Java service):

```
POST /api/v1/documents/extract    (multipart/form-data)
```

| Parameter | Required | Description |
|-----------|----------|-------------|
| file | yes | Document image |
| documentType | no | Hint for document type |
| issuingCountry | no | Hint for issuing country |
| provider | no | Force a specific provider |
| requestId | no | Caller-supplied request ID |

Other endpoints: `GET /api/v1/health`, `GET /api/v1/providers`, `GET /api/v1/providers/{providerName}/health`.

_Full request/response examples to be added after Phase 2 is verified._

## Configuration

Key properties (Java `application.properties`):

```
document.provider.primary=PADDLE_OCR
document.provider.fallback=GEMINI_VISION
gemini.enabled=false
document.storage.enabled=false
document.confidence.minimum=0.80
```

Secrets (API keys, tokens) are supplied through environment variables or secure external configuration. **Never commit credentials.**

## Privacy and security

- No permanent image storage by default (`document.storage.enabled=false`).
- Cloud providers (Gemini and others) are disabled by default. Documents are never sent externally unless explicitly enabled.
- No passport numbers, OCR text or personal data in logs.
- Service-to-service API token authentication.
- Check local data-protection requirements (e.g. Malaysia PDPA) before enabling any cloud provider.

## Provider status

| Provider | Status |
|----------|--------|
| PaddleOCR | Operational (Python service + Java `PaddleOcrProvider` verified end-to-end) |
| Gemini Vision | Not started |
| Google Document AI | Not started |
| Azure Document Intelligence | Not started |
| AWS Textract | Not started |
| Commercial ID | Not started |

A provider is marked operational only after real integration tests pass.

## Documentation

- [paddleocr-service/README.md](paddleocr-service/README.md) (Phase 1)
- [document-service/README.md](document-service/README.md) (Phase 2)
- [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md)
