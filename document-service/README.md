# Document Extraction Service (Java 8)

Spring Framework `3.2.18.RELEASE` (Spring MVC, XML configuration, no Spring Boot) packaged as `document-service.war` and deployed to Tomcat 9 as `ROOT.war`.

## Endpoints

- `POST /api/v1/documents/extract` (`multipart/form-data`: `file` required; `documentType`, `issuingCountry`, `provider`, `requestId`, `debug` optional)
- `GET /api/v1/health` (service readiness + downstream provider health; stays `UP` even if PaddleOCR is down)
- `GET /api/v1/providers`
- `GET /api/v1/providers/{providerName}/health`

## Confidence Scoring Rule (Phase 3)

Per-field confidence is derived in Java from PaddleOCR's per-line OCR confidence (`MrzParser` + `ProviderReconciliationService`):

- **MRZ line confidence (`mrzConf`)**: `MrzParser.parse` averages the PaddleOCR line confidences across the MRZ lines (`averageLineConfidence`). Because PaddleOCR reports one confidence per line, all fields parsed from the same MRZ share that baseline score.
- **MRZ-only fields**:
  - When MRZ checksums pass: score = `mrzConf`. Fields covered by ICAO 9303 check digits (`documentNumber`, `dateOfBirth`, `expiryDate`, `optionalData`) are labeled `MRZ_CHECKSUM_VERIFIED`; fields not covered by a check digit (`firstName`, `middleName`, `lastName`, `fullName`, `nationality`, `issuingCountry`, `gender`) are labeled `MRZ_PARSED_UNCHECKED`.
  - When MRZ checksums fail: score = `mrzConf * 0.75`, labeled `MRZ_UNVALIDATED`.
- **Visual-only fields**: score = visual OCR line confidence (`VISUAL_OCR_LINE`).
- **MRZ + Visual agreement**: score = `max(visualConfidence, mrzConf)`, labeled `MRZ_AND_VISUAL_AGREEMENT` (when `mrzConf >= visualConfidence`, multiple agreeing fields share `mrzConf`).
- **MRZ vs Visual conflict**: score = `min(visualConfidence, mrzConf) * 0.70`, labeled `RECONCILED_CONFLICT_MRZ` or `RECONCILED_CONFLICT_VISUAL`, and `manualVerificationRequired` is flagged `true`.
- **Important note**: Confidence scores reflect MRZ checksum verification and visual-zone agreement more than raw image quality; this is **not** an image-quality score.
- **OCR correction rule (unchecked MRZ fields)**: When character correction (`0`->`O`, `1`->`I`, `5`->`S`, `8`->`B`, `2`->`Z`) changes an unchecked alphabetic MRZ field, if it yields a valid ISO 3166 alpha-3 code or is corroborated by `MRZ_AND_VISUAL_AGREEMENT`, a small penalty (`document.mrz.ocr.iso.correction.penalty=0.95`) is applied without forcing `REVIEW_REQUIRED`. Otherwise `document.mrz.ocr.unchecked.penalty=0.85` is applied with `MRZ_OCR_CORRECTED_UNCHECKED` and `REVIEW_REQUIRED`.
- **MyKad specifics**: MyKad has no MRZ, so `firstName` and `lastName` are `null` and the holder's name is returned in `fullName`. `documentNumber` includes dashes (`YYMMDD-PB-####`). Non-citizen cards labeled `BUKAN WARGANEGARA` keep `issuingCountry="MYS"` and `nationality=null` and return `REVIEW_REQUIRED` with reason `NATIONALITY_NOT_DETERMINED`.

## Configuration (Environment Variables)

- `PADDLEOCR_URL` (default `http://localhost:8000`, `http://paddleocr:8000` in Compose)
- `PADDLEOCR_CONNECT_TIMEOUT_MS` (default `5000`)
- `PADDLEOCR_READ_TIMEOUT_MS` (default `30000`)
- `PADDLEOCR_CONNECT_RETRIES` (default `1`)
- `DOCUMENT_API_TOKEN` (caller token validated via constant-time `MessageDigest.isEqual` on `X-API-Token` or `Authorization: Bearer`; empty disables auth with a startup warning in local dev)
- `PADDLEOCR_API_TOKEN` (internal token forwarded to Python `paddleocr` via `X-API-Token`)
- `DOCUMENT_STORAGE_ENABLED` (default `false`)
- `DOCUMENT_INCLUDE_DEBUG` (default `false`; when `true` or `debug=true` is passed on `/extract`, includes `rawTextBlocks`, `mrzCandidates`, `mrz.rawLines`, and `mrz.ocrCorrections` in the response)
- `DOCUMENT_VALIDATION_EXPIRED_ACTION` (default `REVIEW`; `WARN`, `REVIEW`, or `REJECT` when a document's `expiryDate` is in the past)
- `DOCUMENT_MYKAD_GENDER_CONFLICT_PREFER` (default `IC_PARITY`; `IC_PARITY` or `PRINTED_LABEL` when MyKad IC parity conflicts with printed `LELAKI`/`PEREMPUAN` label)

## Validation Status & Response Semantics

- `success`: `true` when processing completed without an unhandled error (even if `validation.status` is `REVIEW_REQUIRED` or `REJECTED`).
- Response shape: `mrz`, `confidence`, `validation`, and `provider` are nested inside `document` (field key `documentType`).
- Discrepancy shape (generic across passports and MyKad): `{field, sources: [{name, value}], selectedSource, selectedValue}`.
- `document.validation.status`: `ACCEPTED`, `REVIEW_REQUIRED`, or `REJECTED`, with machine-readable `validation.reasons` (e.g., `MRZ_CHECKSUM_FAILED`, `FIELD_DISCREPANCY`, `LOW_CONFIDENCE_CRITICAL_FIELD`, `GENDER_PARITY_CONFLICT`, `EXPIRED`, `IC_DATE_INVALID`, `HINT_CONFLICT`, `LOW_CLASSIFICATION_CONFIDENCE`, `MRZ_OCR_CORRECTED_UNCHECKED`, `NATIONALITY_NOT_DETERMINED`).
- `document.validation.valid`: `true` **only** when `status == ACCEPTED`. QikRes should rely on `validation.status`.
- For `REJECTED` results, extracted fields remain populated in `document`.
