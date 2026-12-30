# QikRes ID Document Extraction

A provider-independent microservice system that receives an identity document image, recognizes its contents, extracts and normalizes the identity fields, validates them, and returns standardized JSON to QikRes.

> **Status:** Phase 3 + Phase 3b complete, awaiting approval (passports including structural TD3/fuzzy keywords, MyKad, Singapore NRIC, Philippine PhilSys ID, identity-card header fallback, reconciliation & validation). Gemini Vision fallback (Phase 4) not started yet. See [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) for current progress.

## What this system does

- Accepts a document image for currently supported types: passports (TD3/TD1/TD2 MRZ), Malaysian MyKad, Singapore NRIC, and Philippine PhilSys ID. Indonesian KTP is **not** implemented yet (returns `UNSUPPORTED_DOCUMENT`).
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

### Request error handling

| HTTP status | Error code | When returned |
|-------------|------------|---------------|
| `400` | `INVALID_REQUEST` | Missing required multipart `"file"` part, missing parameter, malformed multipart/body, or empty file |
| `400` | `INVALID_IMAGE` | Invalid/corrupt image content or unsupported image format |
| `401` | `UNAUTHORIZED` | Missing or invalid API token (when `DOCUMENT_API_TOKEN` is configured) |
| `405` | `INVALID_REQUEST` | Wrong HTTP method (e.g., `GET` on `/api/v1/documents/extract`) |
| `413` | `IMAGE_TOO_LARGE` | Uploaded file exceeds the configured maximum size (10 MB) |
| `415` | `INVALID_REQUEST` | No multipart body or wrong `Content-Type` (e.g., `application/json`) |
| `422` | `DOCUMENT_NOT_RECOGNIZED` | Blank image, non-document (e.g., shopping list), or unrecognized layout |
| `422` | `UNSUPPORTED_DOCUMENT` | Recognized document type without an implemented profile (e.g., KTP or unmatched ID-card header) |
| `422` | `IMAGE_QUALITY_TOO_LOW` | Image too blurry or below minimum dimensions |
| `503` | `PROVIDER_UNAVAILABLE` | PaddleOCR service unreachable or not ready |
| `504` | `PROVIDER_TIMEOUT` | PaddleOCR service timed out |

## Configuration

Key properties (Java `application.properties`):

```
document.provider.primary=PADDLE_OCR
document.provider.fallback=GEMINI_VISION
gemini.enabled=false
document.storage.enabled=false
document.confidence.minimum=0.80
document.validation.expired.action=REVIEW
document.response.include.debug=false
```

### Response semantics & field notes

- `success`: processing completed without an unhandled error.
- `document` contains canonical fields (`documentType`, `documentNumber`, `firstName`, `middleName`, `lastName`, `fullName`, `nationality`, `dateOfBirth`, `gender`, `issueDate`, `expiryDate`, `address`, `issuingCountry`) with `mrz`, `confidence`, `validation`, and `provider` nested inside `document`.
- `document.validation.status`: `ACCEPTED` | `REVIEW_REQUIRED` | `REJECTED`. `document.validation.valid` is `true` **only** when `status == ACCEPTED`. QikRes should key on `status`.
- `guestAction` (Phase 3c, additive on both successful and error responses; omitted on 401/malformed developer errors): `CONFIRM` | `CHECK_AND_CORRECT` | `RETAKE` | `USE_OTHER_DOCUMENT` | `TRY_LATER`, plus `fieldsToCheck` listing fields the guest should review. Single table in `GuestActionResolver`. Name-only `FIELD_DISCREPANCY` (when a printed name was read) returns the printed name and `CHECK_AND_CORRECT`; any non-name discrepancy returns `RETAKE`. Lost `<<` matching joined printed names keeps `MRZ_NAME_SEPARATOR_MISSING` with no `FIELD_DISCREPANCY` and `CHECK_AND_CORRECT`.
- Informational reasons that may appear alongside `ACCEPTED`:
  - `VISUAL_NAME_REJECTED_LABEL`: a label-like/digit-containing visual-zone name candidate was discarded while valid MRZ name fields were kept cleanly.
  - `EXPIRED`: only when `document.validation.expired.action=WARN` (the default `REVIEW` forces `REVIEW_REQUIRED`, and `REJECT` forces `REJECTED`).
- All other reasons (`MRZ_CHECKSUM_FAILED`, `MRZ_LENGTH_MISMATCH`, `MRZ_LINE1_MISSING`, `MRZ_NAME_SEPARATOR_MISSING`, `MRZ_SINGLE_NAME_UNCONFIRMED`, `MRZ_REFINE_MISMATCH`, `NAME_NOT_CONFIRMED`, `NAME_FIELD_OVERLAP`, `FIELD_DISCREPANCY`, `LOW_CONFIDENCE_CRITICAL_FIELD`, `LOW_CLASSIFICATION_CONFIDENCE`, `HINT_CONFLICT`, `INVALID_DATE_FORMAT`, `NATIONALITY_NOT_DETERMINED`, `GENDER_PARITY_CONFLICT`, `NRIC_CHECK_LETTER_FAILED`, `NRIC_OCR_AMBIGUOUS_DIGIT`, `MRZ_OCR_CORRECTED_UNCHECKED`) force `REVIEW_REQUIRED` (or `REJECTED` when paired with fatal errors).
- A passport may be `ACCEPTED` only if the visual-zone surname was read and matches the MRZ surname (after normalization), or one complete OCR text block outside the MRZ equals the MRZ surname exactly (no fuzzy matching). Otherwise the MRZ surname is still returned with `REVIEW_REQUIRED` and `NAME_NOT_CONFIRMED`.
- Passports without a surname (e.g., Malaysian passports printing a single `Nama/Name`, `Nama`, `Name`, or `Full Name` field with no `<<` inside the MRZ name core) compare letters only (ignoring spaces, `<`, `/`, `'`, `-`, and `.`). On exact match, `fullName` is returned as printed (`lastName`/`firstName`/`middleName` are `null`) with no `MRZ_NAME_SEPARATOR_MISSING`/`NAME_NOT_CONFIRMED`/`MISSING_REQUIRED_FIELD`, and the passport may be `ACCEPTED`. On mismatch, `REVIEW_REQUIRED` with `FIELD_DISCREPANCY` returns the printed name. When no printed name is read, the MRZ name (`<` as spaces) is returned as `fullName` with `REVIEW_REQUIRED` and `NAME_NOT_CONFIRMED`. A missing `<<` never invalidates line 2 check digits; note that **gender and nationality have no MRZ check digit of their own**.
- Passport visual gender accepts exact `M`, `MALE`, `L-M`, `L/M` (`M`) and `F`, `FEMALE`, `P-F`, `P/F` (`F`). Visual dates also accept lost-space formats such as `06MAR 2002` and `08AUG2026`. `issueDate` is returned when printed and read (optional). Label matching accepts `rn`/`m` confusion (e.g., `Sumame` = `Surname`).
- Latest test run (2026-12-30): **106 JUnit tests in 13 classes** (`0` failures, `0` errors) and **38 pytest passed** (including `real_model`).
- When given names come from the visual zone, they are split into `firstName` and `middleName` the same way as MRZ given names (e.g., `"JOHN WEI"` -> `firstName: "JOHN"`, `middleName: "WEI"`).
- Second-pass MRZ refinement (`_refine_mrz_candidates`) compares both readings with `<` stripped: identical letters/digits may adopt the second reading; differing line 2 prefers valid check digits; differing line 1 keeps the first reading and sets `refineMismatch=true` (forcing `REVIEW_REQUIRED` / `MRZ_REFINE_MISMATCH` unless the visual zone confirms the name). `rawTextBlocks` always retains the first (full-page) reading, and `mrzCandidates[].refinedText` exposes the second reading when debug is enabled.
- Cases that return `REJECTED`:
  - `documentNumber` is missing (`MISSING_REQUIRED_FIELD`).
  - Document type is `UNKNOWN` / unrecognized with missing required fields (`MISSING_REQUIRED_FIELD`).
  - When document type is recognized and `documentNumber` was read, other missing required fields (e.g., `fullName` / `lastName`) return `REVIEW_REQUIRED` with `MISSING_REQUIRED_FIELD` (not `REJECTED`).
  - Invalid or unreadable `dateOfBirth` or `expiryDate` format returns `REVIEW_REQUIRED` (not `REJECTED`), sets that date field to `null`, and retains reason `INVALID_DATE_FORMAT`.
  - Expired document when `document.validation.expired.action=REJECT` (`EXPIRED`).
  - Explicit fatal validation errors from a profile (e.g., MyKad `IC_DATE_INVALID` when YYMMDD is an impossible calendar date).
- Discrepancies use one generic shape for passports and MyKad: `{field, sources: [{name, value}], selectedSource, selectedValue}`.
- `rawTextBlocks`, `mrzCandidates`, `mrz.rawLines`, and `mrz.ocrCorrections` are omitted unless `DOCUMENT_INCLUDE_DEBUG=true` or multipart `debug=true`.
- Confidence scores reflect MRZ checksum verification and visual-zone agreement more than image quality; they are **not** image-quality scores.
- MyKad has `firstName`/`lastName` as `null`, puts the holder's name in `fullName`, and includes dashes in `documentNumber` (`YYMMDD-PB-####`). Because the MyKad name is printed once and cannot be cross-checked, a MyKad is **never** `ACCEPTED`: it always returns extracted fields with `REVIEW_REQUIRED` and `NAME_NOT_CONFIRMED` (plus `MYKAD_NAME_ADDRESS_AMBIGUOUS` when the name/address boundary is unclear or multi-line without `BIN`/`BINTI`/`A/L`/`A/P`).
- Singapore NRIC (`SGP_NRIC`): validates check letter (`[STFGM]#######[A-Z]`; `M` prefix unvalidated with warning), keeps `firstName`/`lastName` `null` and uses `fullName`, does **not** extract race or country of birth (data minimisation), and returns `nationality: null` with `REVIEW_REQUIRED` / `NATIONALITY_NOT_DETERMINED`.
- Philippine PhilSys (`PHL_PHILSYS`): extracts 16-digit dashed `documentNumber` (format check only, no public check digit), `firstName`/`middleName`/`lastName`/`fullName`, `dateOfBirth` (including merged month names like `JANUARY01,1990`), and light-normalized `address` (non-critical). Standalone `PHL` emblem mark is not a labelled nationality field, so `nationality` is `null` with `REVIEW_REQUIRED` / `NATIONALITY_NOT_DETERMINED`.
- Python container defaults in `docker-compose.dev.yml`: `PYTHONFAULTHANDLER=1`, `MAX_INFERENCE_DIMENSION=1600`, `rec_batch_num=1`, `shm_size: "512m"`, `mem_limit: "3g"` (measured OCR memory peak is about **1.5 GiB**, replacing the earlier 1.8 GiB assumption).

## Supported document profiles

| Profile ID | Document type | Country | Status |
|------------|---------------|---------|--------|
| `PASSPORT_DEFAULT` | `PASSPORT` | Any (TD3/TD1/TD2 MRZ) | Operational (structural TD3 fallback + fuzzy multilingual keywords + `O`/`0` doc-number equivalence) |
| `MYS_MYKAD` | `MYKAD` | `MYS` | Operational (IC parity/DOB cross-check, `BUKAN WARGANEGARA` -> `NATIONALITY_NOT_DETERMINED`) |
| `SGP_NRIC` | `NRIC` | `SGP` | Operational (check-letter validation for S/T/F/G; M unvalidated; race/country-of-birth excluded) |
| `PHL_PHILSYS` | `PHILSYS` | `PHL` | Operational (16-digit dashed format check; merged month-name dates; light address normalization) |
| `IDN_KTP` | `KTP` | `IDN` | **Not implemented** (stub, returns HTTP 422 `UNSUPPORTED_DOCUMENT`) |
| _(other ID cards)_ | _(header fallback)_ | Any | **Not implemented** (returns HTTP 422 `UNSUPPORTED_DOCUMENT` when a clear ID-card header matches) |

## Known limitations

- `issueDate` is not reliably extracted from passports even when printed (OCR label variants/misreads such as `LovAusstellungsdatum/Date ol` or `Petsa ng parcakaloobA Dote ofissue` miss the exact label matcher).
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
| PaddleOCR | Operational (Python OCR + Java classification, MRZ, MyKad, reconciliation & validation verified) |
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
