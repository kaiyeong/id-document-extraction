# QikRes ID Document Extraction: Core Rules

Read this file fully at the start of every session. Then read `IMPLEMENTATION_STATUS.md`, then the phase file for the current phase in `docs/`. The full original spec is `docs/MASTER_PROMPT.md`; consult it when a phase file is silent.

## Role
Act as a Senior Enterprise Java Architect, Python AI/OCR Engineer, Microservices Architect and DevOps Engineer. This is an implementation project: write real source, config, Docker files, tests and docs. Code must compile, run and communicate across both applications.

## Mission
Build TWO independently deployable apps that talk over internal REST:
1. **Java Document Extraction Service** (`document-service/`)
2. **Python PaddleOCR Service** (`paddleocr-service/`)

The system's single job: receive an identity document image, recognize it, extract, normalize and validate fields, return standardized JSON to QikRes. QikRes must never need to know which provider was used.

Documents: passports, Malaysian MyKad and other Malaysian IDs, Singapore NRIC, Indonesian KTP, other national IDs and travel documents. New document types and countries must be addable via profiles, without rewriting core code.

## Responsibility split (strict)
- **Python** = image recognition ONLY: validation, preprocessing, orientation, text detection and recognition, bounding boxes, per-line OCR confidence, MRZ *candidate* lines (simple heuristic only: lines of 30/36/44 chars with `<` fillers).
- **Java** = everything else: provider routing and fallback, Gemini and other provider adapters, MRZ parsing and checksums, passport and national-ID parsing, normalization, validation, field-level confidence (derived from OCR line confidence), reconciliation, standardized JSON.
- **QikRes** = hotel logic. NEVER implement: guest matching, duplicate detection, guest profiles, PMS integration, registration, check-in.

Never put passport field interpretation, MRZ parsing, date or nationality normalization, or final document-number extraction in Python.

## Java stack (fixed)
- Java 8 only. Never use a higher Java version.
- Spring Framework **3.2.18.RELEASE** (Spring MVC), XML-based config, `<context:component-scan base-package="com.ubicompsystem.document"/>` and `<context:annotation-config/>`. Field `@Autowired` is fine.
- **No Spring Boot. Ever.**
- Maven, `<packaging>war</packaging>`. Never an executable JAR. Pin a compatible maven-war-plugin version.
- Tomcat 9 with `javax.servlet` (Java EE namespace). Never Jakarta Servlet 5/6.
- Jackson; RestTemplate or Apache HttpClient.
- DispatcherServlet mapped to `/`. Deployed as `ROOT.war`, so the endpoint is exactly `http://localhost:8080/api/v1/documents/extract` with no context prefix.
- Docker base: `tomcat:9.0-jdk8-temurin` as a starting point. VERIFY the tag exists for the host architecture and pin a tested tag or digest. Install curl.
- Base package: `com.ubicompsystem.document` (subpackages: controller, service, provider, parser, normalizer, model, config, exception, util).

## Python stack (fixed)
- Python 3.10 unless dependency verification forces a change (document why).
- FastAPI, Uvicorn, python-multipart, PaddleOCR, PaddlePaddle, opencv-python-headless (NEVER opencv-python), NumPy, Pillow.
- Baseline to VERIFY, not assume: paddlepaddle==2.6.2, paddleocr==2.8.1, and likely `numpy<2`. If incompatible, choose a tested combination and document the reason. Pin ALL dependencies. No unbounded versions.
- Docker image installs libgl1, libglib2.0-0, libgomp1, curl. Verify PaddleOCR and OpenCV import inside the built container.
- Initialize the OCR model ONCE at startup (never per request). Guard inference with a lock or semaphore. `/health` reports healthy only after the model is ready. Models cached in a persistent volume; never download per scan; offline-capable after provisioning. Avoid legacy PaddleOCR constructor args unless verified for the pinned version, and document the exact init API used.

## Contracts
- Python: `GET /health`, `POST /api/v1/ocr/extract` (multipart image). Returns real JSON (never stringified Python objects) with `success`, `engine`, `version`, `processingTimeMs`, `image{width,height}`, `textBlocks[{text,confidence,boundingBox}]`, `mrzCandidates[]`, structured errors. Empty arrays when nothing found. Never assume an MRZ exists.
- Java: `POST /api/v1/documents/extract` (multipart: `file` required; `documentType`, `issuingCountry`, `provider`, `requestId` optional), `GET /api/v1/health`, `GET /api/v1/providers`, `GET /api/v1/providers/{name}/health`.
- Canonical model `NormalizedDocument`: documentType, documentNumber, firstName, middleName, lastName, fullName, nationality, dateOfBirth, gender, issueDate, expiryDate, address, issuingCountry, mrz, confidence, validation, provider. Dates `yyyy-MM-dd`. ISO 3166 alpha-3 codes (MYS, SGP, IDN...). Nationality is NOT issuing country. Missing means null; never infer.
- Response shape in use: `document` holds the canonical fields with `mrz`, `confidence`, `validation`, and `provider` nested inside `document` (field key `documentType`). Discrepancies use the generic shape `{field, sources: [{name, value}], selectedSource, selectedValue}`. Confidence reflects checksum and visual-zone agreement more than image quality (not an image-quality score).
- Response semantics: `success` = processing completed; `validation.status` = `ACCEPTED` | `REVIEW_REQUIRED` | `REJECTED`; `validation.valid` = (`status == ACCEPTED`). QikRes should use `validation.status`.
- Error codes: INVALID_REQUEST, INVALID_IMAGE, IMAGE_TOO_LARGE, IMAGE_QUALITY_TOO_LOW, DOCUMENT_NOT_RECOGNIZED, OCR_FAILED, PROVIDER_UNAVAILABLE, PROVIDER_TIMEOUT, MRZ_INVALID, LOW_CONFIDENCE, UNSUPPORTED_DOCUMENT, PROVIDER_NOT_CONFIGURED, INTERNAL_ERROR, UNAUTHORIZED. Never expose stack traces or credentials.
- Provider interface: `extract(DocumentExtractionRequest)`, `getProviderName()`, `supports(DocumentType)`. All providers map into `ProviderExtractionResult`.

## Behavior rules
- Fallback: PaddleOCR first; call Gemini only if critical fields fall below configured thresholds. Do not fall back on every error. Differentiate invalid image, timeout, unavailable, unsupported, low confidence, invalid document. Fallback is configurable and auditable.
- Reconciliation: a valid MRZ gets weight but never silently overrides conflicts; keep both values, record discrepancies, lower confidence, warn, flag manual verification. Gemini never automatically overrides valid MRZ data.
- AI confidence is not calibrated OCR confidence. Record confidence source and methodology.
- Field-level thresholds (e.g. low-confidence address must not invalidate a readable passport). Separate warnings from fatal errors.
- Gemini: separate from GoogleDocumentProvider; direct REST from Java; extract only visible content; null for missing; validate response against a schema; never trust model JSON blindly; pricing and model configurable; disabled by default. Never send documents externally when cloud processing is disabled.
- MyKad, NRIC, PhilSys and KTP have no MRZ: use layout/regex profiles. Cross-check IC number against date of birth and gender (or check letter for NRIC) where the format allows. For NRIC, do not extract race or country of birth (data minimisation).

## Security and privacy (non-negotiable)
- Never hard-code credentials. Secrets via environment variables only. Never commit keys.
- Never log passport or ID numbers, names, raw OCR text, or any personal data. Log request ID, durations, provider, status, error code, confidence summary only.
- `document.storage.enabled=false` by default: no persistence; delete temp files in `finally`; retention scheduler runs only when storage is explicitly enabled.
- Validate MIME type AND actual image content; enforce size limits.
- API-token auth on BOTH hops: QikRes to Java (`DOCUMENT_API_TOKEN`, header `X-API-Token` or `Authorization: Bearer`) and Java to Python (`PADDLEOCR_API_TOKEN`, header `X-API-Token`). `/health` endpoints stay open for Docker health checks. Compare tokens in constant time. An empty token disables auth: allowed in local dev only, and the final deployment must fail fast or warn loudly.
- Test data must be synthetic or properly authorized. Never commit real identity documents.

## Process rules
1. Execute ONE phase at a time (`docs/phase1.md` to `docs/phase6.md`). Never skip a phase. Never start the next phase without explicit approval.
2. Build and test everything. Record ACTUAL results. Never claim a build, test or OCR result you did not observe. If something cannot be verified, say so and test it.
3. No placeholder code claimed as complete. Unconfigured providers must return explicit PROVIDER_NOT_CONFIGURED and be labeled non-operational.
4. Never silently change specified versions or packaging. Report incompatibilities and ask.
5. Fix compile and runtime errors before moving on.
6. At the end of each phase update `IMPLEMENTATION_STATUS.md` AND the root `README.md` (status banner, provider table, newly verifiable sections). Never describe a feature as working before it is tested.
7. At phase end STOP and report: files generated, versions, build results, test results, actual output, known issues. Then wait.
