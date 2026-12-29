# Phase 3b: Singapore NRIC and Philippine national ID profiles

**Start only after Phase 3 is approved** (docs/FIX_PHASE3_TASK.md finished and checked). Read AGENTS.md and IMPLEMENTATION_STATUS.md first. Do NOT start Phase 4. Never claim a result you did not observe: rebuild, rerun, paste real output.

## Scope
1. Implement profile `SGP_NRIC` (a stub exists; today it returns UNSUPPORTED_DOCUMENT).
2. Add a new profile `PHL_PHILSYS` (Philippine Identification Card, PhilSys). It does not exist today and returns DOCUMENT_NOT_RECOGNIZED.
3. Improve classification so a recognizable identity card with no matching profile returns UNSUPPORTED_DOCUMENT instead of DOCUMENT_NOT_RECOGNIZED.

The Philippine PASSPORT already works (Phase 3). Do not change its behavior. Follow the profile mechanism already used for MyKad; no country conditionals in core code. Follow the existing naming convention for document types (MYKAD, NRIC) and use `PHILSYS` for the Philippine card.

## 1. SGP_NRIC
Observed OCR on `samples/Singapore-NRIC.png` (words are often merged, e.g. `IDENTITYCARD NO.S8076606H`):
`REPUBLICOF SINGAPORE`, `IDENTITYCARD NO.S8076606H`, `ZHANG JIZHANG`, `Race`, `CHINESE`, `Date of birth`, `07-07-1980`, `Sex`, `M`, `Country-ofbirth`, `CHINA`. The Chinese-script name was read as "3K" (the OCR model is Latin only): ignore it, never output it.

- Number pattern `[STFGM]#######[A-Z]`. Validate the check letter: weights 2,7,6,5,4,3,2 on the 7 digits; T and G add 4 to the sum; sum mod 11 indexes a table: S and T use `JZIHGFEDCBA`; F and G use `XWUTRQPNMLK`. (Specimen `S8076606H` is valid: sum 124, remainder 3, letter H.) Add M handling only if you can state the table from an authoritative source; otherwise mark M as unvalidated with a warning. A bad check letter or an unreadable letter gives REVIEW_REQUIRED with a reason code (e.g. NRIC_CHECK_LETTER_FAILED); an OCR O/0, I/1 confusion in the digits must not be silently repaired without a warning.
- Extract: documentNumber, fullName (firstName and lastName stay null, like MyKad), dateOfBirth (printed DD-MM-YYYY, normalize to yyyy-MM-dd), gender.
- issuingCountry SGP. **Nationality is not printed** (cards go to citizens and permanent residents): nationality null, REVIEW_REQUIRED with reason NATIONALITY_NOT_DETERMINED, same as the non-citizen MyKad.
- Do NOT extract race or country of birth (not in the canonical model, and race is sensitive data; data minimisation). Do not add them to the response. If you think they are needed, ask first.
- No expiry on this card: expiryDate null, no EXPIRED reason.
- Back-of-card address is out of scope for this task; if only the front is presented, address stays null (no guessing).

## 2. PHL_PHILSYS
Observed OCR on `samples/Philippine_National_Id.jpg`: `REPUBLIKA NG PILIPINAS`, `Republic of the Philippines`, `PAMBANSANG PAGKAKAKILANLAN`, `Philippine IdentificationCard`, `1234-5678-9101-1213`, `Apelyido/Last Name`, `DELA CRUZ`, `Mga Pangalan/Given Names`, `JUAN`, `Gitnang Apelyido/Middle Name`, `MARTINEZ`, `Petsa ng Kapanganakan/Date of Birth`, `JANUARY01,1990`, `PHL`, `Tirahan/Address`, `833 SISA ST.BRGY526ZONE52SAMPALOKMANILA`, `CITY,METROMANILA`.

- Extract: documentNumber (the 16-digit PhilSys number; keep the printed dash format, consistent with the MyKad decision, and document it), lastName, firstName, middleName (this card prints the middle name in its own field: return it), dateOfBirth (month names with merged text: `JANUARY01,1990` becomes 1990-01-01; handle all 12 English month names, upper or mixed case), address.
- Address: return what OCR read with light normalization only (a space after `.` and `,`). Do not invent word breaks or fill gaps. Give it its own confidence and keep it non-critical (a low-confidence address must not invalidate the card).
- issuingCountry PHL. Set nationality only if the card prints it as a labelled field; otherwise null with NATIONALITY_NOT_DETERMINED. Report which you found for this sample (the OCR read a standalone `PHL`: say what it is next to).
- gender and expiryDate: null unless printed; no EXPIRED handling.
- No public check digit is assumed for the number: validate format only (16 digits). Do not claim checksum validation.
- Status follows the same rules as everything else (REVIEW_REQUIRED if a critical field is missing or below its threshold). State which status the sample gets and why.

## 3. Classification
- A clear identity-card header (e.g. "Identity Card", "Identification Card", "Republic of ...") with no matching profile returns UNSUPPORTED_DOCUMENT with a message naming the likely card type if known.
- Random text must still be rejected. `blank.png`, `not_a_document.png` (a shopping list) and the Philippine PASSPORT behavior must not change.
- Use fuzzy keyword matching tolerant of OCR errors (merged words, one or two wrong characters).

## Privacy
No document numbers, names or addresses in logs (mask numbers if a log line is unavoidable). Specimen images only in the repo.

## Tests
Table-driven unit tests for: NRIC check letter (valid, wrong letter, T and G offsets, unreadable letter), PhilSys number format, month-name date parsing (all months, merged text), address normalization, classification (NRIC, PhilSys, header-without-profile, random text, blank). Integration tests with `samples/Singapore-NRIC.png` and `samples/Philippine_National_Id.jpg`. Generate synthetic images with fictional data for the corrupted-check-letter case.

## Expected results (verify and paste real output)
| Sample | Expected |
|--------|----------|
| Singapore-NRIC.png | documentType NRIC, documentNumber S8076606H, fullName ZHANG JIZHANG, dateOfBirth 1980-07-07, gender M, issuingCountry SGP, nationality null, status REVIEW_REQUIRED, reason NATIONALITY_NOT_DETERMINED |
| Singapore NRIC, corrupted check letter | REVIEW_REQUIRED with the check-letter reason |
| Philippine_National_Id.jpg | documentType PHILSYS, number 1234-5678-9101-1213, lastName DELA CRUZ, firstName JUAN, middleName MARTINEZ, dateOfBirth 1990-01-01, address as read, issuingCountry PHL |
| blank.png, not_a_document.png | DOCUMENT_NOT_RECOGNIZED, HTTP 422 |
| Philippine_Passport-1.png | unchanged: PASSPORT, REVIEW_REQUIRED, MRZ_CHECKSUM_FAILED, EXPIRED |
| All other existing samples | unchanged |

Rerun every image in `samples/` and paste the full status table (status, reasons, HTTP code). Run `mvn test` and `pytest` and paste the counts. Update the README profile table, IMPLEMENTATION_STATUS.md and AGENTS.md (keep it under 12,000 characters). STOP and wait for approval.
