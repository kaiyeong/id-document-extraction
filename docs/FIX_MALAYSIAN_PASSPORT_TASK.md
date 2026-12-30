# Fix task: passports without a surname

Scope: this fix only. Do it before Phase 3c. Follow `AGENTS.md`. Confirm each cause in the code, write failing tests first, then fix. Do not commit. Do not start another phase.

## Background
Many people have no surname. Malaysian passports print one field, `Nama/Name`, and the MRZ then has no `<<` inside the name, only at the end:

    P<MYSAINA<CONTOH<BINTI<UJIAN<<<<<<<<<<<<<<<<

This is a correct MRZ, not an OCR error. An earlier rule treats every name without `<<` as damaged. That rule was too strict: it returns no name for a passport that was read perfectly.

## Evidence (one scan through the running service; personal details removed)
- Both MRZ lines were read at 44 characters and all five check digits passed.
- The printed name was read at 0.95 directly below `Nama/Name`, with the same letters as the MRZ name.
- The result had no `fullName`, `lastName` or `firstName`, with `MRZ_NAME_SEPARATOR_MISSING`, `MISSING_REQUIRED_FIELD` and `LOW_CONFIDENCE_CRITICAL_FIELD`.
- Birth date, gender, expiry and issuing country were marked `MRZ_UNVALIDATED` (0.73) although their check digits passed.
- `mrz.valid` and `mrzChecksumValid` were false, and the classifier reported `STRUCTURAL_TD3_MRZ_CHECKSUM_FAILED`, although no check digit failed.

## Required behaviour
1. **Single name field.** Recognise `Nama/Name`, `Nama`, `Name` and `Full Name` as a full-name label. Do not confuse them with `Surname` or `Given names`.
2. **No `<<` in the MRZ name:** compare letters only (ignore spaces, `<`, `/`, `'`, `-` and `.`).
   - The printed full name has exactly the same letters: the name is confirmed. Return `fullName` as printed; `lastName`, `firstName` and `middleName` are null. Do not report `MRZ_NAME_SEPARATOR_MISSING`, `NAME_NOT_CONFIRMED` or `MISSING_REQUIRED_FIELD`. The document may be `ACCEPTED`.
   - The printed name differs, even by one letter: `REVIEW_REQUIRED` with `FIELD_DISCREPANCY`. Return the printed name.
   - No printed name was read: return the MRZ name as `fullName`, with `<` as spaces, and `REVIEW_REQUIRED` with `NAME_NOT_CONFIRMED`.
   - Surname and given names are printed separately: keep today's behaviour.
   - Never guess where a surname ends.
3. **Required name:** `fullName` alone is enough. `lastName` and `firstName` may both be null.
4. **Separate the name from the checksums.** A name without `<<` must not make line 2 count as invalid. When the check digits pass, line 2 fields use the validated MRZ source and confidence, `mrzChecksumValid` is true, and the classifier must not report a checksum failure. Gender and nationality have no check digit of their own: say so in the README, but do not lower them only because of the name.
5. **Gender on Malaysian passports** is printed as `P-F` or `L-M`. Accept exactly `P-F`, `P/F`, `L-M` and `L/M`. Keep the exact-match rule, so `MINISTRY` must still not become `M`.
6. **Dates with a lost space**, such as `06MAR 2002` or `08AUG2026`, must be read. This applies to birth, issue and expiry dates.
7. **Issue date:** return it when it is printed and read. It stays optional.
8. **Label confusions:** accept `rn`/`m` in labels ("Sumame" = "Surname"). Also treat the MRZ surname as confirmed when one complete OCR text block outside the MRZ equals it exactly. Ignore labels, country names and country codes. No fuzzy matching on names.

## Tests
- Every case above, using invented names only: `BINTI`, `BIN`, `A/L`, a Chinese-style name without a surname split, a one-letter mismatch, and a missing printed name.
- Regression: `P<MYSTAN<<JOHN<WEI` is unchanged. `PPAUTSPECIMENMARIA` with separately printed names is unchanged. `SPECTMEN` against `SPECIMEN` is still not confirmed.
- Replace any existing test that says a name without `<<` can never be accepted, and list which ones you changed.

## Finish
Run the full JUnit and pytest suites (including real_model), `tools/mrz-holdout/run_holdout.py` and `tools/mykad-names/run_mykad.py`. List every image whose result changed and why. Update README and `IMPLEMENTATION_STATUS.md`. Report and STOP.
