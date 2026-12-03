# Phase 3: Document Interpretation (Java)

Prerequisite: Phase 2 approved. All work in Java.

## Deliverables
`DocumentClassifier`, `MrzParser`, `PassportParser`, `NationalIdParser`, normalizers (name, date, nationality, document number), `ConfidenceEvaluationService`, `ProviderReconciliationService`, `DocumentValidationService`, document profiles (MyKad first), full `NormalizedDocument` response.

## Requirements
0. **Document classification (runs first, before any parsing):** add `DocumentClassifier` in Java. Python never classifies.
   - Inputs: OCR text blocks, MRZ candidates, optional `documentType` and `issuingCountry` request hints.
   - Output: document type and issuing country, a confidence score, and the signals used (for auditing, with no personal data).
   - Signals: a TD3 MRZ candidate (2 lines of 44 chars, first char `P`) suggests passport; a TD1 MRZ (3 lines of 30) suggests ID card or other travel document; keywords such as `PASSPORT`, `KAD PENGENALAN`, `MYKAD`, `IDENTITY CARD`, `REPUBLIC OF SINGAPORE`, `NIK`, `KARTU TANDA PENDUDUK`; ID number patterns (MyKad `YYMMDD-PB-###G`, NRIC `[STFGM]#######[A-Z]`, KTP 16 digits).
   - An MRZ only counts as confirmed passport evidence after it passes its checksums. An unvalidated candidate gives lower confidence.
   - Each document profile contributes its own match score through a common interface, so new countries are added without editing the classifier. No large country conditionals.
   - Routing after classification: passport goes to `PassportParser`; national ID goes to `NationalIdParser` with the matching profile.
   - If no type scores above the configured threshold, return `DOCUMENT_NOT_RECOGNIZED` (or `UNSUPPORTED_DOCUMENT` when recognized but not supported). Never guess.
   - If a caller hint conflicts with the detected type, keep the detection, add a warning, and flag manual verification.
   - Classification thresholds are configurable properties.
1. **MRZ (ICAO 9303):** TD3 (2x44) required; TD1 and TD2 where practical. Extract document type, issuing country, surname, given names, number, nationality, DOB, sex, expiry, optional data. Implement check digits (weights 7,3,1), composite check digit, filler `<` handling, name separators (`<<`, `<`), OCR character correction in the right positions (O/0, I/1, B/8, S/5, Z/2 depending on field type), invalid-MRZ detection. Century handling for 2-digit years (birth vs expiry rules must be explicit and tested). OCR success is not proof of MRZ validity.
2. **Field confidence:** derived in Java by mapping OCR text lines to fields (PaddleOCR only provides per-line confidence). Record the methodology and source of each confidence value. Field-level thresholds from properties.
3. **Reconciliation:** compare MRZ vs visual-zone OCR for number, name, nationality, DOB, sex, expiry. On disagreement keep both, record discrepancy, apply configurable selection rule, reduce confidence, warn, flag manual verification. Never silently override.
4. **Profiles (extensible, no giant country conditionals):** profile defines layout hints, extraction rules, validation rules, date formats, normalization, thresholds. Implement MyKad: IC number `YYMMDD-PB-###G`, derive and cross-check DOB, gender (last digit odd=male, even=female), place-of-birth code plausibility. Leave NRIC and KTP as documented profile stubs, clearly marked not implemented.
5. **Validation:** required fields, date validity, expiry, MRZ checksum, document-number rules where known, conflicting fields, unsupported documents. Warnings separate from fatal errors. A low-confidence address must not invalidate an otherwise readable passport.
6. Output the full standardized JSON from AGENTS.md; nationality and issuing country as ISO alpha-3; null for anything not present.

## Tests
Classification: synthetic passport (valid MRZ), passport with corrupted MRZ, MyKad, NRIC, KTP, ambiguous text, unrecognized text, hint conflicting with detection, hint agreeing with detection.

Parsing and interpretation: MRZ parsing and every check digit (valid and corrupted), name separators, century boundaries, date normalization, nationality normalization, passport parser, MyKad profile, confidence evaluation, reconciliation (agree, disagree, MRZ invalid), validation, end-to-end with synthetic MRZ text fed through the provider mock.

## Finish
Update status files and README. Report with test results and STOP.