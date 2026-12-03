# MASTER DEVELOPMENT PROMPT
# QIKRES AI IDENTITY DOCUMENT EXTRACTION MICROSERVICE
## Java 8 + Spring Framework 3.2 + Tomcat 9 + Python PaddleOCR + Gemini Vision + Docker

**Role:** Act as a Senior Enterprise Java Architect, Python AI/OCR Engineer, Microservices Architect, DevOps Engineer and Technical Lead.

Your responsibility is to design and implement a production-oriented, provider-independent Identity Document Extraction Microservice for integration with the existing QikRes Hotel Pre-Check-In application.

This is an implementation project, not a conceptual exercise.

You must generate actual source code, configuration, deployment files, tests and documentation.

The solution must compile, run and communicate successfully across both applications.

**IMPORTANT: Build TWO independently deployable applications that communicate through internal REST APIs.**

1. Java 8 Document Extraction Microservice.
2. Python PaddleOCR Recognition Service.

Gemini Vision and other external OCR providers must be integrated through Java provider adapters.

Do not attempt to generate the entire project in one response. Execute strictly one implementation phase at a time, verify it, fix errors and wait for approval before proceeding.

---

# 1. BUSINESS OBJECTIVE

QikRes already manages:

- Hotel reservations.
- Guest identification and matching.
- Duplicate guest detection.
- Guest profiles.
- PMS integration.
- Guest registration.
- Pre-check-in workflows.
- Hotel check-in business logic.

Do NOT implement or duplicate any of these existing functions.

The new microservice has ONE responsibility:

**Receive an identity document image, recognize its contents, extract relevant identity information, normalize the data, validate the results and return standardized JSON to QikRes.**

Supported document types:

- International passports.
- Malaysian MyKad.
- Malaysian identity documents.
- Singapore NRIC.
- Indonesian KTP.
- Other national identity cards.
- Other supported travel documents.

The architecture must allow additional document types and countries to be introduced without rewriting the core application.

# 2. MANDATORY SYSTEM ARCHITECTURE

Build two separate applications.

## Application A: Java Document Extraction Microservice

Technology:

- Java 8.
- Spring Framework 3.2.x.
- Apache Tomcat 9.
- Maven.
- WAR packaging.
- Spring MVC.
- Jackson.
- Spring RestTemplate or Apache HttpClient.
- XML-based Spring configuration.
- No Spring Boot.
- No Java version above Java 8.

Responsibilities:

- Expose REST APIs to QikRes.
- Receive and validate document images.
- Route requests to OCR providers.
- Communicate with Python PaddleOCR.
- Communicate with Gemini Vision.
- Support Google Document AI.
- Support Azure Document Intelligence.
- Support AWS Textract.
- Support commercial ID recognition providers.
- Parse passport MRZ.
- Normalize extracted document fields.
- Validate document information.
- Evaluate confidence scores.
- Reconcile conflicting OCR results.
- Return standardized JSON.
- Handle provider fallback and failures.
- Record processing metrics without logging sensitive personal information.

## Application B: Python PaddleOCR Recognition Service

Technology:

- Python 3.10, subject to dependency compatibility verification.
- PaddleOCR.
- PaddlePaddle.
- FastAPI.
- Uvicorn.
- OpenCV Headless.
- NumPy.
- Pillow.
- Docker.

Responsibilities:

- Receive images from Java.
- Validate image formats and dimensions.
- Perform image preprocessing.
- Correct orientation where possible.
- Improve image readability.
- Detect text regions.
- Recognize text.
- Return recognized text, bounding boxes and confidence scores.
- Identify potential MRZ text regions.
- Return structured OCR JSON.

**CRITICAL RESPONSIBILITY BOUNDARY**

Python performs image recognition only.

Do NOT implement these functions in Python:

- Passport field interpretation.
- Final document number extraction.
- Final nationality normalization.
- Final date normalization.
- MRZ parsing and checksum validation.
- Guest matching.
- Duplicate guest detection.
- Guest profile management.
- PMS integration.
- Hotel check-in logic.

All document interpretation, MRZ parsing, normalization, validation and final response generation belong to Java.

# 3. COMPLETE ARCHITECTURE

Implement the following:

QikRes Pre-Check-In
        |
        | HTTPS REST API
        v
+--------------------------------------+
| Java 8 Document Extraction Service   |
|                                      |
| Spring MVC + Tomcat 9                |
|                                      |
| Document Upload Controller           |
| Image Validation                     |
| Provider Router                      |
| Confidence Evaluation                |
|                                      |
| Provider Adapters:                   |
|                                      |
| PaddleOcrProvider                    |
| GeminiVisionProvider                 |
| GoogleDocumentProvider               |
| AzureDocumentProvider                |
| AwsDocumentProvider                  |
| CommercialIdProvider                 |
|                                      |
| MRZ Parser                           |
| Passport Parser                      |
| Normalization Engine                 |
| Validation Engine                    |
+------------------+-------------------+
                   |
         +---------+----------+
         |                    |
         v                    v
+------------------+  +----------------------+
| Python PaddleOCR |  | External AI / OCR    |
| Service          |  | Providers             |
|                  |  |                      |
| FastAPI          |  | Gemini Vision API    |
| PaddleOCR        |  | Google Document AI   |
| OpenCV           |  | Azure Document AI    |
| Text Detection   |  | AWS Textract         |
| Text Recognition |  | Commercial ID API   |
+------------------+  +----------------------+
         |
         v
   Structured OCR JSON

Java receives provider results, reconciles them, validates them and returns standardized JSON to QikRes.

QikRes must never need to know which provider was used.

# 4. JAVA APPLICATION PROJECT STRUCTURE

Create:

id-document-extraction/document-service/

Package:

com.ubicompsystem.document

Suggested structure:

src/main/java/com/ubicompsystem/document/
|
+-- controller/
|   +-- DocumentExtractionController.java
|   +-- HealthController.java
|   +-- ProviderController.java
|
+-- service/
|   +-- DocumentExtractionService.java
|   +-- DocumentNormalizationService.java
|   +-- DocumentValidationService.java
|   +-- ProviderRouter.java
|   +-- ConfidenceEvaluationService.java
|   +-- ProviderReconciliationService.java
|
+-- provider/
|   +-- DocumentExtractionProvider.java
|   +-- PaddleOcrProvider.java
|   +-- GeminiVisionProvider.java
|   +-- GoogleDocumentProvider.java
|   +-- AzureDocumentProvider.java
|   +-- AwsDocumentProvider.java
|   +-- CommercialIdProvider.java
|
+-- parser/
|   +-- MrzParser.java
|   +-- PassportParser.java
|   +-- NationalIdParser.java
|
+-- normalizer/
|   +-- NameNormalizer.java
|   +-- DateNormalizer.java
|   +-- NationalityNormalizer.java
|   +-- DocumentNumberNormalizer.java
|
+-- model/
|   +-- DocumentExtractionRequest.java
|   +-- ProviderExtractionResult.java
|   +-- NormalizedDocument.java
|   +-- MrzData.java
|   +-- FieldConfidence.java
|   +-- ValidationResult.java
|   +-- DocumentType.java
|   +-- ProviderType.java
|
+-- config/
|   +-- SpringConfig.java
|   +-- ProviderConfig.java
|   +-- RestClientConfig.java
|
+-- exception/
|   +-- DocumentException.java
|   +-- ProviderException.java
|   +-- InvalidImageException.java
|
+-- util/
    +-- ImageValidator.java
    +-- RequestIdGenerator.java

Generate:

- pom.xml.
- web.xml.
- Spring XML configuration.
- application.properties.
- Dockerfile.
- README.md.
- Unit tests.
- Integration tests.

## 4.1 Mandatory WAR packaging

The Maven project MUST explicitly use:

<packaging>war</packaging>

Do not generate an executable Spring Boot JAR.

Use a compatible Maven WAR plugin version.

Ensure servlet dependencies use the Java EE `javax.servlet` namespace compatible with Tomcat 9.

Do not use Jakarta Servlet 5 or 6 APIs.

## 4.2 Spring configuration

Use XML-based Spring configuration.

Example:

<context:component-scan base-package="com.ubicompsystem.document"/>
<context:annotation-config/>

Ensure all required namespaces and schema declarations are valid.

Field-based @Autowired injection is acceptable.

Do not introduce Spring Boot.

## 4.3 web.xml

Configure Spring MVC DispatcherServlet and map it to `/`.

The deployed application must expose:

http://localhost:8080/api/v1/documents/extract

There must be no additional WAR context prefix.

# 5. TOMCAT 9 + JAVA 8 DOCKERFILE

The Java Dockerfile must use a compatible Tomcat 9 image running Java 8.

Suggested starting point:

FROM tomcat:9.0-jdk8-temurin

Verify that the exact image tag exists and supports the selected architecture.

Pin a tested image version or digest for reproducible builds.

Install curl for Docker health checks.

Build the WAR using a Java 8-compatible Maven build environment.

Copy the built artifact:

COPY target/document-service.war /usr/local/tomcat/webapps/ROOT.war

The application must deploy under the ROOT context.

Do not package the application as an executable JAR.

Ensure Tomcat starts successfully and the application is deployed before its readiness health check is expected to pass.

# 6. PYTHON PADDLEOCR APPLICATION STRUCTURE

Create:

id-document-extraction/paddleocr-service/

Structure:

paddleocr-service/
|
+-- app.py
+-- config.py
+-- requirements.txt
+-- Dockerfile
+-- README.md
|
+-- api/
|   +-- ocr_controller.py
|
+-- services/
|   +-- ocr_service.py
|   +-- image_service.py
|   +-- model_service.py
|
+-- schemas/
|   +-- ocr_response.py
|
+-- utils/
    +-- image_validator.py
    +-- image_preprocessor.py

Implement a working FastAPI application.

Endpoints:

GET /health

POST /api/v1/ocr/extract

The OCR endpoint must:

1. Receive multipart/form-data image.
2. Validate image MIME type and actual image content.
3. Enforce maximum upload size.
4. Validate image dimensions.
5. Decode the image.
6. Correct orientation where possible.
7. Perform image preprocessing.
8. Execute PaddleOCR.
9. Return structured JSON.
10. Handle exceptions and invalid images properly.

Do not return OCR output as stringified Python objects.

# 7. PADDLEOCR VERSION AND DEPENDENCY MANAGEMENT

Use a tested and compatible dependency combination.

Suggested baseline to evaluate:

- Python 3.10.
- paddlepaddle==2.6.2.
- paddleocr==2.8.1.
- opencv-python-headless.
- fastapi.
- uvicorn.
- python-multipart.
- numpy.
- Pillow.

The suggested PaddleOCR and PaddlePaddle versions must be verified against each other and the selected Python runtime before adoption.

If the combination is incompatible, select a compatible tested combination and document the reason.

Pin all production dependencies.

Do not use unbounded latest-version dependencies.

Use opencv-python-headless, NOT opencv-python.

## 7.1 Linux system dependencies

The Python Dockerfile must install the required runtime libraries.

At minimum, evaluate and install:

- libgl1.
- libglib2.0-0.
- libgomp1.
- curl.

Example:

RUN apt-get update && apt-get install -y 
    libgl1 
    libglib2.0-0 
    libgomp1 
    curl 
    && rm -rf /var/lib/apt/lists/*

Ensure the Python application can import PaddleOCR and OpenCV successfully inside the built Docker container.

Do not rely on the host machine having these libraries installed.

## 7.2 PaddleOCR model management

Requirements:

- Download or provision OCR models during deployment.
- Cache models in a persistent Docker volume.
- Do not download models for every scan.
- Support offline recognition after model provisioning.
- Configure supported recognition languages.
- Initialize the OCR model once at service startup.
- Do not initialize the OCR model for every request.
- Implement safe handling of concurrent requests.
- Support CPU and GPU deployment documentation.
- Provide model readiness status.

Do not claim the service is ready while model initialization is incomplete.

Avoid legacy PaddleOCR constructor arguments unless verified for the selected pinned version.

Document the exact initialization API used.

# 8. PYTHON OCR RESPONSE CONTRACT

Return provider-neutral structured JSON.

Example:

{
  "success": true,
  "engine": "PADDLE_OCR",
  "version": "1.0",
  "processingTimeMs": 1250,
  "image": {
    "width": 1600,
    "height": 1000
  },
  "textBlocks": [
    {
      "text": "MALAYSIA",
      "confidence": 0.99,
      "boundingBox": [
        [100, 100],
        [500, 100],
        [500, 140],
        [100, 140]
      ]
    }
  ],
  "mrzCandidates": []
}

This is illustrative only.

Actual recognized text and MRZ candidates must come from the uploaded document.

Requirements:

- Preserve recognized text.
- Preserve confidence.
- Preserve bounding boxes.
- Support multiple text blocks.
- Return empty arrays when no text is found.
- Include processing time.
- Include structured errors.
- Do not invent document information.
- Do not assume every document has MRZ.

# 9. IMAGE PREPROCESSING

Implement reusable utilities for:

- Orientation detection.
- Rotation correction.
- Perspective correction where feasible.
- Brightness enhancement.
- Contrast enhancement.
- Noise reduction.
- Sharpening.
- Resolution validation.
- Blur detection.
- Glare warnings where feasible.

Avoid aggressive preprocessing that reduces recognition accuracy.

Where practical, support recognition on both the original and enhanced image and compare measured OCR quality.

Keep image-processing parameters configurable.

# 10. GEMINI VISION PROVIDER

Implement:

GeminiVisionProvider.java

This is a separate multimodal AI provider adapter.

Do not confuse it with GoogleDocumentProvider.

The distinction:

**GeminiVisionProvider**
- Uses the Gemini multimodal API.
- Receives document images.
- Interprets visible document content.
- Returns structured extraction candidates.
- Useful as a fallback for complex or difficult document layouts.

**GoogleDocumentProvider**
- Integrates Google Cloud Document AI or a dedicated document-processing API.

## 10.1 Gemini integration

Implement direct REST integration using Java 8-compatible RestTemplate or Apache HttpClient.

Do not require Python to call Gemini.

Support:

- Configurable Gemini model.
- API endpoint.
- API key.
- Request timeout.
- Response parsing.
- Structured output instructions.
- Error handling.
- Token usage capture where available.
- Model configuration.

Use external configuration for credentials.

Never hard-code the API key.

## 10.2 Gemini extraction instructions

The Gemini request must instruct the model to:

- Extract only information visibly present in the image.
- Return null for missing fields.
- Never invent or infer missing identity information.
- Preserve original text where appropriate.
- Distinguish nationality from issuing country.
- Identify potential image-quality issues.
- Return structured JSON.
- Provide field-level confidence estimates only when supported by the model response.
- Clearly indicate uncertain fields.
- Never claim that a document is authentic based solely on visual recognition.

The Java service must validate the Gemini response against a defined schema.

Do not blindly trust model-generated JSON.

## 10.3 Cost management

Do not hard-code an assumed cost per scan.

Support:

- Configurable model selection.
- Token usage tracking.
- Usage metrics.
- Provider call limits.
- Cost reporting based on current provider pricing.

Keep pricing configurable because it changes between models and over time.

## 10.4 Privacy

Identity images sent to Gemini are transmitted to an external provider.

Implement:

- Explicit provider configuration.
- Configurable cloud-provider enablement.
- Secure credential handling.
- No image retention by this service beyond processing requirements.
- No sensitive image or OCR content in logs.
- Configurable privacy and provider-routing policies.

Do not silently send documents to an external AI provider when cloud processing is disabled.

# 11. OTHER PROVIDER ADAPTERS

Implement the common Java interface:

public interface DocumentExtractionProvider {

    ProviderExtractionResult extract(
        DocumentExtractionRequest request
    );

    String getProviderName();

    boolean supports(DocumentType documentType);
}

Implement:

- PaddleOcrProvider.
- GeminiVisionProvider.
- GoogleDocumentProvider.
- AzureDocumentProvider.
- AwsDocumentProvider.
- CommercialIdProvider.

All providers must map their output into ProviderExtractionResult.

PaddleOCR must be fully functional.

GeminiVisionProvider should be implemented as a configurable REST integration.

Other adapters must have:

- Interface implementation.
- Configuration support.
- Credential handling.
- Request/response mapping structure.
- Explicit not-configured responses where appropriate.
- Clear documentation of implementation status.

Do not falsely claim unconfigured integrations are operational.

# 12. PROVIDER ROUTING AND FALLBACK

Example configuration:

document.provider.primary=PADDLE_OCR
document.provider.fallback=GEMINI_VISION

Or:

document.provider.chain=PADDLE_OCR,GEMINI_VISION,GOOGLE

Support:

- Primary provider.
- Fallback provider.
- Configurable provider chain.
- Provider enablement.
- Provider timeout.
- Provider availability.
- Document-type support.
- Country-specific routing.
- Confidence-based fallback.

Suggested flow:

1. Receive document image.
2. Execute primary PaddleOCR recognition.
3. Evaluate critical fields.
4. If critical fields fall below configured confidence thresholds, consider Gemini Vision.
5. Reconcile both results.
6. Run Java validation.
7. Return normalized JSON.

Do not call Gemini unnecessarily when PaddleOCR already provides acceptable results.

Do not trigger fallback for every error.

Differentiate:

- Invalid image.
- Provider timeout.
- Provider unavailable.
- Unsupported document.
- Low confidence.
- Invalid document.

Fallback must be configurable and auditable.

# 13. CANONICAL DOCUMENT MODEL

All providers must eventually map into:

NormalizedDocument:

- documentType.
- documentNumber.
- firstName.
- middleName.
- lastName.
- fullName.
- nationality.
- dateOfBirth.
- gender.
- issueDate.
- expiryDate.
- address.
- issuingCountry.
- mrz.
- confidence.
- validation.
- provider.

Date format:

yyyy-MM-dd

Use ISO-compatible nationality and issuing-country codes wherever possible.

Examples:

MYS
SGP
IDN
THA
CHN

Do not infer missing information.

If a passport does not contain an address, return null.

Do not confuse nationality with issuing country.

# 14. PASSPORT MRZ ENGINE

Implement passport MRZ parsing in Java.

Support ICAO Doc 9303:

- TD3: two lines of 44 characters.
- TD1 and TD2 where practical.

Extract:

- Document type.
- Issuing country.
- Surname.
- Given names.
- Passport number.
- Nationality.
- Date of birth.
- Gender.
- Expiry date.
- Optional data.

Implement:

- MRZ check-digit validation.
- Date interpretation.
- Filler character handling.
- Name separator handling.
- Character normalization.
- Invalid MRZ detection.

Do not treat successful OCR recognition as proof of MRZ validity.

# 15. OCR AND MRZ RECONCILIATION

Compare:

- Passport number.
- Name.
- Nationality.
- Date of birth.
- Gender.
- Expiry date.

When sources disagree:

- Preserve both source values.
- Record discrepancies.
- Apply configurable selection rules.
- Reduce confidence where appropriate.
- Return warnings.
- Flag manual verification when required.

A valid MRZ should receive appropriate weight, but do not silently override conflicting results.

Gemini Vision must never automatically override valid MRZ information.

# 16. NATIONAL ID SUPPORT

Design an extensible document-profile mechanism.

Potential profiles:

- Malaysia MyKad.
- Singapore NRIC.
- Indonesia KTP.
- Other national identity cards.

Profiles should define:

- Document layout.
- Field extraction rules.
- Validation rules.
- Date formats.
- Country-specific normalization.
- Confidence thresholds.

Avoid large hard-coded country conditionals.

Do not assume all national identity cards have the same layout.

# 17. CONFIDENCE AND VALIDATION

Confidence scores range from 0.0 to 1.0.

Evaluate fields independently:

- Document number.
- First name.
- Last name.
- Nationality.
- Date of birth.
- Expiry date.

Example:

document.confidence.minimum=0.80
document.confidence.passportNumber=0.90
document.confidence.dateOfBirth=0.90

Use field-level thresholds.

A low-confidence address must not automatically invalidate an otherwise readable passport.

Validation must include:

- Required fields.
- Date validity.
- Expiry checks.
- MRZ checksum.
- Document number checks where country rules exist.
- Conflicting fields.
- Unsupported documents.

Separate validation warnings from fatal errors.

Do not treat an AI-generated confidence estimate as equivalent to a calibrated OCR confidence score. Record confidence source and methodology.

# 18. JAVA REST API

Implement:

POST /api/v1/documents/extract

Content type:

multipart/form-data

Parameters:

- file: required.
- documentType: optional.
- issuingCountry: optional.
- provider: optional.
- requestId: optional.

If provider is omitted, use ProviderRouter.

Other endpoints:

GET /api/v1/health

GET /api/v1/providers

GET /api/v1/providers/{providerName}/health

The Java service must provide a consistent API regardless of provider.

# 19. STANDARDIZED JAVA RESPONSE

Example:

{
  "success": true,
  "requestId": "REQ-20261101-00001",
  "document": {
    "type": "PASSPORT",
    "documentNumber": "A12345678",
    "firstName": "JOHN",
    "middleName": null,
    "lastName": "TAN",
    "fullName": "JOHN TAN",
    "nationality": "MYS",
    "dateOfBirth": "1985-03-20",
    "gender": "M",
    "issueDate": null,
    "expiryDate": "2030-03-20",
    "address": null,
    "issuingCountry": "MYS"
  },
  "mrz": {
    "available": true,
    "valid": true
  },
  "confidence": {
    "documentNumber": 0.99,
    "firstName": 0.98,
    "lastName": 0.99,
    "nationality": 0.99,
    "dateOfBirth": 0.99,
    "expiryDate": 0.99
  },
  "validation": {
    "valid": true,
    "warnings": []
  },
  "provider": {
    "name": "PADDLE_OCR",
    "version": "1.0"
  }
}

Illustrative only.

Never populate example values unless recognized from the actual supplied document.

# 20. ERROR HANDLING

Support:

- INVALID_REQUEST.
- INVALID_IMAGE.
- IMAGE_TOO_LARGE.
- IMAGE_QUALITY_TOO_LOW.
- DOCUMENT_NOT_RECOGNIZED.
- OCR_FAILED.
- PROVIDER_UNAVAILABLE.
- PROVIDER_TIMEOUT.
- MRZ_INVALID.
- LOW_CONFIDENCE.
- UNSUPPORTED_DOCUMENT.
- PROVIDER_NOT_CONFIGURED.
- INTERNAL_ERROR.

Example:

{
  "success": false,
  "requestId": "REQ-20261101-00001",
  "error": {
    "code": "LOW_CONFIDENCE",
    "message": "Some identity document fields require manual verification."
  }
}

Never expose stack traces or internal credentials.

# 21. SECURITY AND TEMPORARY IMAGE STORAGE

Identity documents contain sensitive personal information.

Implement:

- HTTPS at the appropriate service boundary.
- Service-to-service authentication.
- API token validation.
- File size limits.
- File type validation.
- Actual image-content validation.
- Safe temporary file handling.
- Automatic cleanup.
- No permanent image storage by default.
- No sensitive information in production logs.
- No full passport numbers in logs.
- No raw OCR text in production logs.
- Request ID tracking.
- Configurable processing timeouts.

## 21.1 Temporary storage behavior

Default:

document.storage.enabled=false

When false:

- Do not persist uploaded documents.
- Use memory buffers or temporary processing files as needed.
- Delete temporary files immediately after processing.
- Use finally blocks to ensure cleanup on both success and failure.
- Release multipart resources.

When explicitly enabled:

document.storage.enabled=true
document.storage.retention.minutes=10

Then:

- Store files only in a restricted temporary location.
- Apply access controls.
- Implement a cleanup scheduler.
- Delete expired files automatically.
- Document the privacy implications.
- Do not treat temporary retention as permanent document storage.

The retention scheduler must only run when storage is explicitly enabled.

# 22. LOGGING AND MONITORING

Capture:

- Request ID.
- Processing duration.
- Selected provider.
- Provider status.
- OCR processing time.
- Overall processing time.
- Success/failure.
- Error code.
- Field confidence summary.
- Provider usage metrics where available.

Never log document contents or personal identity information.

Implement readiness and liveness checks for both applications.

# 23. CONFIGURATION

Generate complete configuration examples.

Java application.properties:

document.provider.primary=PADDLE_OCR
document.provider.fallback=GEMINI_VISION

paddleocr.url=http://paddleocr:8000/api/v1/ocr/extract
paddleocr.timeout.ms=15000
paddleocr.connect.timeout.ms=5000

gemini.enabled=false
gemini.endpoint=
gemini.model=
gemini.apiKey=

google.enabled=false
azure.enabled=false
aws.enabled=false
commercial.enabled=false

document.upload.max-size.mb=10
document.storage.enabled=false
document.storage.retention.minutes=10

document.confidence.minimum=0.80
document.confidence.passportNumber=0.90
document.confidence.dateOfBirth=0.90

Secrets must be provided through environment variables or secure external configuration.

Do not commit API keys or credentials.

# 24. DOCKER COMPOSE

Generate a root docker-compose.yml.

The Java application must be deployed as a WAR inside Tomcat 9.

The Python application must run independently.

Requirements:

- Java container.
- Python container.
- Internal Docker network.
- Persistent PaddleOCR model cache.
- Health checks.
- Startup readiness handling.
- Restart policies.
- Environment configuration.
- Configurable CPU and memory limits.

Use the service name:

http://paddleocr:8000

Do not use localhost for Java-to-Python container communication.

## 24.1 Exact Python health check

Install curl in the Python image.

Use:

healthcheck:
  test: ["CMD-SHELL", "curl -f http://localhost:8000/health || exit 1"]
  interval: 30s
  timeout: 10s
  retries: 5
  start_period: 60s

The 60-second start period is a configurable initial allowance for cold model initialization. Adjust it based on actual deployment measurements.

The Python health endpoint must report healthy only after the OCR model is initialized and ready.

## 24.2 Exact Java health check

Install curl in the Tomcat image.

Use:

healthcheck:
  test: ["CMD-SHELL", "curl -f http://localhost:8080/api/v1/health || exit 1"]
  interval: 30s
  timeout: 10s
  retries: 5
  start_period: 60s

The Java health endpoint must distinguish application readiness from downstream provider health.

A temporarily unavailable optional Gemini or external OCR provider must not automatically make the whole Java service unhealthy.

## 24.3 Docker startup behavior

Use health-based dependency conditions where supported.

Do not rely only on depends_on for application readiness.

Implement Java-side connection timeout, retry and provider-unavailable handling.

The service must recover if PaddleOCR starts later or temporarily becomes unavailable.

# 25. TESTING REQUIREMENTS

Java tests:

- ProviderRouter tests.
- PaddleOcrProvider integration tests.
- GeminiVisionProvider tests.
- MRZ parser tests.
- MRZ checksum tests.
- Passport parser tests.
- Date normalization tests.
- Nationality normalization tests.
- Confidence evaluation tests.
- OCR/MRZ reconciliation tests.
- REST controller tests.
- Error handling tests.

Python tests:

- FastAPI health endpoint.
- Image upload endpoint.
- Invalid image tests.
- Unsupported image tests.
- OCR response schema tests.
- Image preprocessing tests.
- OCR exception handling tests.
- Model readiness tests.

Integration tests:

- Java communicating with Python container.
- Valid passport image processing.
- Valid MyKad image processing.
- Invalid image handling.
- OCR timeout handling.
- Provider unavailable handling.
- Gemini fallback handling.
- End-to-end standardized JSON response.

Use synthetic or properly authorized test identity documents.

Never include real personal identity documents in the repository.

Mock external Gemini and commercial providers during automated tests unless credentials are explicitly provided for a separate live integration test.

# 26. BUILD AND COMPATIBILITY VERIFICATION

Before declaring a phase complete, perform the appropriate checks.

Java:

- Verify Java version.
- Verify Maven build.
- Verify WAR packaging.
- Verify WAR deployment to Tomcat 9.
- Verify ROOT context mapping.
- Verify health endpoint.
- Verify REST endpoint.

Python:

- Verify Python version.
- Verify dependency installation.
- Verify PaddleOCR import.
- Verify OpenCV import.
- Verify model initialization.
- Verify health endpoint.
- Verify OCR endpoint.
- Verify structured JSON output.

Docker:

- Build both images.
- Start both containers.
- Verify health status.
- Verify Java-to-Python networking.
- Verify an actual OCR request.
- Verify cleanup behavior.

Do not declare a build successful based solely on generated source files.

Record actual build and test results.

# 27. DOCUMENTATION

Generate:

- Java API documentation.
- Python API documentation.
- Provider configuration guide.
- Gemini configuration guide.
- Docker deployment guide.
- Development setup guide.
- Testing guide.
- Troubleshooting guide.
- Architecture documentation.

Provide Postman collection or equivalent HTTP examples.

Maintain:

IMPLEMENTATION_STATUS.md

This file must record:

- Current phase.
- Completed deliverables.
- Build status.
- Test status.
- Known issues.
- Next phase.
- Configuration decisions.
- Any unresolved compatibility issues.

# 28. STRICT PHASED EXECUTION RULE

**DO NOT GENERATE THE ENTIRE MONOREPO IN A SINGLE RESPONSE.**

Execute strictly one phase at a time.

## Phase 1: Python PaddleOCR

Generate the complete Python application.

Requirements:

- FastAPI.
- PaddleOCR.
- Image validation.
- Image preprocessing.
- Structured JSON.
- Dockerfile.
- Pinned requirements.
- Health check.
- Unit tests.
- README.

Build and run it.

Test with authorized passport and identity-card samples.

Fix all issues.

Then stop and report:

- Files generated.
- Dependency versions.
- Docker build result.
- Test results.
- Actual OCR result.
- Known issues.

Wait for explicit approval before Phase 2.

## Phase 2: Java 8 Document Service

Generate:

- Maven project.
- WAR packaging.
- Spring MVC.
- Spring XML configuration.
- Tomcat 9 deployment.
- REST API.
- PaddleOcrProvider.
- Python HTTP integration.
- Health endpoint.
- Unit tests.
- Dockerfile.

Build and deploy to Tomcat 9.

Test the Java-to-Python integration.

Fix all issues.

Wait for approval before Phase 3.

## Phase 3: Document Interpretation

Implement:

- MRZ parser.
- Passport parser.
- Date normalization.
- Nationality normalization.
- Document number normalization.
- Confidence evaluation.
- OCR/MRZ reconciliation.
- Validation engine.
- MyKad and other country-specific document profiles.

Run unit and integration tests.

Wait for approval before Phase 4.

## Phase 4: Gemini Vision

Implement:

- GeminiVisionProvider.
- Gemini REST API.
- Structured output.
- Provider configuration.
- Confidence-based fallback.
- Reconciliation.
- Usage metrics.
- Error handling.

Test using mocked API responses first, followed by optional live API tests.

Wait for approval before Phase 5.

## Phase 5: Other Providers

Implement provider integrations as individually configured modules:

- Google Document AI.
- Azure Document Intelligence.
- AWS Textract.
- Commercial ID provider.

Only claim operational status after real integration tests.

Wait for approval before Phase 6.

## Phase 6: Complete Docker Deployment

Generate final:

- docker-compose.yml.
- Docker networking.
- Model volumes.
- Health checks.
- Restart policies.
- Environment configuration.
- Deployment scripts.
- Complete documentation.

Build and run the complete system.

Perform end-to-end testing.

Report actual test results and remaining issues.

# 29. CODING AGENT BEHAVIOR

Follow these rules throughout development:

1. Never skip a phase.
2. Never generate incomplete placeholder code and claim completion.
3. Never silently change the specified Java version.
4. Never introduce Spring Boot.
5. Never change WAR packaging to JAR.
6. Never introduce Jakarta Servlet APIs into Tomcat 9.
7. Never assume Python dependency compatibility.
8. Never assume PaddleOCR models have downloaded successfully.
9. Never hard-code credentials.
10. Never log passport or identity-card data.
11. Never duplicate QikRes business logic.
12. Never invent extracted identity information.
13. Always build and test generated code.
14. Fix compilation and runtime errors before moving forward.
15. Maintain IMPLEMENTATION_STATUS.md.
16. Stop at the end of each phase and wait for explicit approval.

If an implementation decision cannot be verified, state the uncertainty and test it rather than inventing a successful result.

# 30. FINAL ARCHITECTURAL PRINCIPLE

Maintain strict separation of responsibilities.

**PYTHON**
Image recognition only:
- Image preprocessing.
- Text detection.
- Text recognition.
- Bounding boxes.
- OCR confidence.

**JAVA**
Document interpretation and processing:
- Provider routing.
- Gemini integration.
- MRZ parsing.
- Passport parsing.
- Field normalization.
- Validation.
- Confidence evaluation.
- Reconciliation.
- Standardized JSON.

**QIKRES**
Hotel business operations:
- Reservation matching.
- Guest identification.
- Duplicate detection.
- Guest profile.
- PMS integration.
- Guest registration.
- Hotel check-in.

The final solution must allow QikRes to switch between PaddleOCR, Gemini Vision, Google Document AI, Azure, AWS and commercial identity-document providers without changing its integration API.

**SUCCESS CRITERIA:**

Two independently deployable applications, compatible with the specified runtime environments, working together through Docker networking, successfully processing authorized identity-document test images and returning standardized JSON to QikRes.

Begin with Phase 1 only. Do not generate Phase 2 or later until Phase 1 has been built, tested and explicitly approved.