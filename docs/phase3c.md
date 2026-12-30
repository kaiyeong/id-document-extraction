# Phase 3c: Guest action

Prerequisite: Phase 3 and 3b, and `docs/FIX_MALAYSIAN_PASSPORT_TASK.md`, approved and committed. Follow `AGENTS.md`.

## Why
QikRes is a guest self-service portal. A guest cannot act on `REVIEW_REQUIRED`, and a new photo does not always help: MyKad, NRIC and PhilSys always return `REVIEW_REQUIRED`. The service must say what the guest should do next.

## Requirement
Add `guestAction` to the response, for successful results and for errors. It is additive: do not change `status`, `valid`, `reasons`, HTTP codes or any extraction rule.

| `guestAction` | Meaning |
|---|---|
| `CONFIRM` | Details are ready. The guest checks and confirms. |
| `CHECK_AND_CORRECT` | Details were read, but some need a careful check or are not printed on the document. A new photo would not help. |
| `RETAKE` | A better photo is likely to help. |
| `USE_OTHER_DOCUMENT` | This document cannot be used. |
| `TRY_LATER` | The service has a problem. It is not the guest's fault. |

Apply the first rule that matches:

1. Provider unavailable, timeout or internal error: `TRY_LATER`.
2. `UNSUPPORTED_DOCUMENT`, or reason `EXPIRED`: `USE_OTHER_DOCUMENT`.
3. `DOCUMENT_NOT_RECOGNIZED`, `IMAGE_QUALITY_TOO_LOW`, `INVALID_IMAGE`, `IMAGE_TOO_LARGE`, or status `REJECTED`: `RETAKE`.
4. Any of these reasons: `RETAKE`.
   `LOW_CONFIDENCE_CRITICAL_FIELD`, `LOW_CLASSIFICATION_CONFIDENCE`, `MISSING_REQUIRED_FIELD`, `INVALID_DATE_FORMAT`, `IC_DATE_INVALID`, `MRZ_LINE1_MISSING`, `MRZ_LENGTH_MISMATCH`, `MRZ_CHECKSUM_FAILED`, `GENDER_PARITY_CONFLICT`, `NRIC_CHECK_LETTER_FAILED`, `NRIC_OCR_AMBIGUOUS_DIGIT`
   - `FIELD_DISCREPANCY`:
     - Only name fields (`lastName`, `firstName`, `middleName`, `fullName`) differ and a printed name was read: `CHECK_AND_CORRECT` (return the printed name and add those fields to `fieldsToCheck`).
     - Any other field differs (e.g. `documentNumber`, `nationality`, dates, `gender`), or no printed name was read: `RETAKE`.
5. Status `ACCEPTED`: `CONFIRM`.
6. Everything else, including any reason not listed here: `CHECK_AND_CORRECT`.

When the MRZ name has lost its `<<` (e.g. `SPECIMENMARIA`) and the printed surname and given names joined together have the same letters (`SPECIMEN` + `MARIA`), do not report `FIELD_DISCREPANCY`; keep `MRZ_NAME_SEPARATOR_MISSING` and `REVIEW_REQUIRED`, with `guestAction: CHECK_AND_CORRECT`. The `discrepancies` list must always match the returned document fields.

A missing nationality on NRIC or PhilSys (`NATIONALITY_NOT_DETERMINED`) is not printed on the card, so it must never cause `RETAKE` by itself.

`MRZ_NAME_SEPARATOR_MISSING` must never cause `RETAKE` by itself: many passports, including Malaysian ones, have no surname, and a new photo cannot change that.

Authentication errors (401) and malformed requests are developer errors and get no `guestAction`.

Also add `fieldsToCheck`: the names of fields the guest should look at carefully (for example `fullName` for `NAME_NOT_CONFIRMED`, `nationality` when it is null).

Keep the mapping in one class with one table, not spread over the profiles. QikRes counts the attempts; the service stays stateless.

## Tests (failing first)
- One test per rule, and one for the order: `EXPIRED` with `LOW_CONFIDENCE_CRITICAL_FIELD` gives `USE_OTHER_DOCUMENT`.
- A clean MyKad gives `CHECK_AND_CORRECT` with `fullName` in `fieldsToCheck`, never `RETAKE`.
- NRIC and PhilSys with only `NATIONALITY_NOT_DETERMINED` give `CHECK_AND_CORRECT`.
- An unknown reason code gives `CHECK_AND_CORRECT`.
- Every reason code in the code base is covered by the table or by rule 6. List any that this file does not mention.

## Finish
Update README and `IMPLEMENTATION_STATUS.md`. Run the full JUnit and pytest suites (including real_model), `run_holdout.py` and `run_mykad.py`. Results must match Phase 3. Do not commit. Report and STOP.
