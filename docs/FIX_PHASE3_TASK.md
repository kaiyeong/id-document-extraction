# Phase 3 final fix list (consolidated, supersedes earlier fix messages)

Read AGENTS.md, IMPLEMENTATION_STATUS.md and docs/phase3.md first. Do ONLY the tasks below. Do NOT start Phase 4. Never claim a result you did not observe: rebuild, rerun, paste real output.

## Already verified by manual testing (do not redo, do not regress)
- validation.status / valid / reasons exist and behave as specified for the original samples.
- MyKad: valid number, gender-parity conflict, invalid IC date, blank image (422), not_a_document (422).
- Checksum warnings name the failed field. Passport visual/MRZ discrepancies are recorded with both values.
- Java recovers when the PaddleOCR container restarts (503 then normal).

## Tasks

### A. Passport correctness
1. `synthetic_passport_mys_valid.png` returns REVIEW_REQUIRED with MRZ_OCR_CORRECTED_UNCHECKED even though "MYS" has no ambiguous characters. Show which field was changed, the original and corrected values (in a debug view only, never in production logs), and fix the cause. The warning text must name the field.
2. `synthetic_passport_mys_one_given.png` returns LOW_CLASSIFICATION_CONFIDENCE while the two-given and three-given variants are fine. Show the classification signals and raw MRZ candidates for it, and fix the cause. middleName must be null for a single given name.
3. Deterministic correction rule (configurable): if OCR character correction in an alphabetic MRZ field (nationality, issuing country) produces a valid ISO 3166 alpha-3 code, apply only a small confidence penalty and do NOT force manual review. Keep REVIEW_REQUIRED when the corrected value is not a known code. (Note: "UTO" in the ICAO specimen is not an ISO code, so that sample stays REVIEW_REQUIRED.)
4. Results must not flip on trivial OCR noise: the same content at JPEG quality 20 was ACCEPTED while the clean image was not. After tasks 1 and 3, rerun and report.

### B. MyKad / national ID
5. `synthetic_mykad_non_citizen.png` ("BUKAN WARGANEGARA") currently returns ACCEPTED with nationality null and no reasons. Nationality is a critical field: return REVIEW_REQUIRED with reason NATIONALITY_NOT_DETERMINED and a warning mentioning the non-citizen label. Keep issuingCountry = MYS and nationality null (never MYS).

### C. Response contract
6. Use ONE generic discrepancy shape for passports and MyKad: `sources: [{name, value}]`, `selectedSource`, `selectedValue`, plus `field`. Remove the MyKad-specific icParityValue / printedLabelValue and passport mrzValue / visualValue keys (or keep only if documented as aliases).
7. Do not report derived fields (fullName) as separate low-confidence warnings when lastName/firstName already are.
8. Verify rawTextBlocks, mrzCandidates and mrz.rawLines are returned ONLY when the debug flag is enabled (default off). Report the flag name.
9. Verify the expiry policy exists: `document.validation.expired.action=WARN|REVIEW|REJECT`, default REVIEW. Document it.
10. Update AGENTS.md (keep it under 12,000 characters) and the README with: success = processing completed; valid = (status == ACCEPTED); QikRes should key on status; the response shape actually in use (mrz/confidence/validation/provider nested inside `document`, key `documentType`); the confidence note below.
11. Document in the README that confidence reflects checksum and visual-zone agreement more than image quality; it is not an image-quality score. MyKad has firstName/lastName null and uses fullName; documentNumber for MyKad includes dashes.

### D. Python service reliability
12. The PaddleOCR container died once silently (Restarts=1, no traceback, OOMKilled unavailable after restart) while processing a 750x380 image. It did not reproduce in 30 sequential and 5 parallel requests. Do NOT guess a fix. Add diagnostics:
    - PYTHONFAULTHANDLER=1
    - log a "request received" line (request ID, width, height, byte size, no content) BEFORE processing, and process RSS memory at start and end of each request
    - explicit shm_size and memory limit in docker-compose.dev.yml (document the values)
    - confirm inference is serialized by a lock or semaphore and show where
13. Memory grows with new image sizes (about 777 -> 929 -> 1017 -> 1185 MiB across varied images; repeats of one image add nothing). Add a configurable maximum image side (resize before OCR, preserving aspect ratio) and report memory over images at 7 different sizes (900, 1100, 1300, 1700, 2000, 2400, 3000 px wide) before and after.
14. Add a soak script (30 sequential + 5 parallel requests + the varied-size run) and report memory and restart count.

## Verification (run for real, paste actual output)
Rebuild with `docker compose -f docker-compose.dev.yml up -d --build --force-recreate`, then run `mvn test` and `pytest`, then run every image in `samples/` and report status, reasons, nationality, firstName/middleName, overall confidence and HTTP code:

| Sample | Expected |
|--------|----------|
| synthetic_passport_valid (expired ICAO specimen) | REVIEW_REQUIRED, reasons include EXPIRED |
| synthetic_passport_bad_checksum | REVIEW_REQUIRED, MRZ_CHECKSUM_FAILED |
| synthetic_passport_visual_mismatch | REVIEW_REQUIRED, FIELD_DISCREPANCY (documentNumber, lastName) |
| synthetic_passport_mys_valid | ACCEPTED, reasons empty |
| synthetic_passport_mys_one_given | ACCEPTED, middleName null |
| synthetic_passport_mys_three_given | ACCEPTED, firstName JOHN, middleName WEI MING |
| synthetic_passport_mys_blur1 / blur15 / jpeg20 / half | ACCEPTED (or a clear, justified quality rejection) |
| synthetic_mykad_valid | ACCEPTED |
| synthetic_mykad_gender_mismatch | REVIEW_REQUIRED, GENDER_PARITY_CONFLICT |
| synthetic_mykad_invalid_date | REJECTED, IC_DATE_INVALID |
| synthetic_mykad_non_citizen | REVIEW_REQUIRED, NATIONALITY_NOT_DETERMINED, nationality null |
| blank, not_a_document | error DOCUMENT_NOT_RECOGNIZED, HTTP 422 |
| Philippine ID sample (if present) | UNSUPPORTED_DOCUMENT or DOCUMENT_NOT_RECOGNIZED, no guessed fields |

Update IMPLEMENTATION_STATUS.md (include the unexplained crash as a known issue if not reproduced) and README. STOP and wait for approval.
