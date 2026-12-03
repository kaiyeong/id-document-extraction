# Document Extraction Service (Java 8)

Spring Framework `3.2.18.RELEASE` (Spring MVC, XML configuration, no Spring Boot) packaged as `document-service.war` and deployed to Tomcat 9 as `ROOT.war`.

## Endpoints

- `POST /api/v1/documents/extract` (`multipart/form-data`: `file` required; `documentType`, `issuingCountry`, `provider`, `requestId` optional)
- `GET /api/v1/health` (service readiness + downstream provider health; stays `UP` even if PaddleOCR is down)
- `GET /api/v1/providers`
- `GET /api/v1/providers/{providerName}/health`

## Phase 2 Scope

In Phase 2, `PaddleOcrProvider` calls the Python PaddleOCR service over internal REST (`paddleocr.url`) and returns `rawTextBlocks` and `mrzCandidates` in `DocumentExtractionResponse`. Field interpretation, MRZ parsing, and normalization arrive in Phase 3.

## Configuration (Environment Variables)

- `PADDLEOCR_URL` (default `http://localhost:8000`, `http://paddleocr:8000` in Compose)
- `PADDLEOCR_CONNECT_TIMEOUT_MS` (default `5000`)
- `PADDLEOCR_READ_TIMEOUT_MS` (default `30000`)
- `PADDLEOCR_CONNECT_RETRIES` (default `1`)
- `DOCUMENT_API_TOKEN` (caller token validated via constant-time `MessageDigest.isEqual` on `X-API-Token` or `Authorization: Bearer`; empty disables auth with a startup warning in local dev)
- `PADDLEOCR_API_TOKEN` (internal token forwarded to Python `paddleocr` via `X-API-Token`)
- `DOCUMENT_STORAGE_ENABLED` (default `false`)
