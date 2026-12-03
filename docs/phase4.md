# Phase 4: Gemini Vision

Prerequisite: Phase 3 approved.

## Requirements
1. `GeminiVisionProvider` (separate from GoogleDocumentProvider): direct REST from Java 8. Configurable endpoint, model, API key (environment variable only), timeout. Disabled by default (`gemini.enabled=false`).
2. Prompt instructs the model to extract only visible information, return null for missing fields, never invent or infer, preserve original text, distinguish nationality from issuing country, flag image-quality issues, mark uncertain fields, and never assess authenticity. Request structured JSON output.
3. Validate the response against a defined schema in Java. Reject or degrade malformed output. Never trust it blindly.
4. Capture token usage when returned. Usage metrics, per-period call limits, configurable pricing for cost reporting (no hard-coded prices).
5. Record Gemini confidence as AI-estimated, distinct from OCR confidence, with source and methodology noted.
6. **Fallback logic in `ProviderRouter`:** call Gemini only when critical fields from PaddleOCR fall below field-level thresholds, and only when cloud processing is enabled. Differentiate invalid image, timeout, unavailable, unsupported, low confidence; do not fall back on every error. Log fallback decisions (reason, provider, no PII) for audit.
7. Reconcile PaddleOCR/MRZ and Gemini results using Phase 3 logic. Gemini never overrides a valid MRZ automatically.
8. Privacy: if cloud processing is disabled, never send the image externally; return a clear result instead. Document PDPA considerations in the Gemini guide.

## Tests
Mocked Gemini responses first (valid, malformed JSON, schema violations, timeout, 429/5xx, disabled, usage metadata), fallback trigger and non-trigger cases, reconciliation with conflicts. Live tests only if the user supplies a key, in a separate opt-in test profile.

## Finish
Update status files and README (Gemini status reflects only what was actually tested). Report and STOP.
