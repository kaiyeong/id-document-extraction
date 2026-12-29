# Fix task: MRZ selection and parsing on varied layouts

Scope: Phase 3 fix only. Do not start Phase 4. Follow `AGENTS.md`.

Work in this order and STOP where told:
1. Confirm each cause below in the code (file and line). If the code disagrees with this file, say so.
2. Write failing tests and show them failing.
3. Fix one problem at a time.
4. Run the acceptance checks, report real output, and STOP for approval.

Do not add rules for a specific country, file name or sample image. Mark anything not run as "not verified".

## Evidence

Measured through the running service with `debug=true`, using `mrz-diagnosis/mrz_diag.py` on 21 layout variants and 8 synthetic controls.

- Malaysian synthetic pages: 7 of 7 `ACCEPTED`. Austrian: 1 of 7. Korean: 0 of 7.
- Document codes `P<`, `PM` and `PP` all pass on synthetic pages, at the top and at the bottom of the frame. The document code is not the cause.
- Synthetic pages with no MRZ return 422. That is correct and must stay.

## Problems

### A. Python drops MRZ line 2 when it contains no `<`
Korean `center_white_portrait`, `rot_minus4_dark`, `rot_plus4_grey`, `top_left_grey`: OCR read both lines, but `mrzCandidates` contains only line 1. The missing line is:

    M123A45670K0R8702010F3008150V20000000000000000

It is kept only in the `bottom_white` and `landscape_grey` frames, which suggests a position rule combined with a `<` rule.

### B. Ordinary text becomes a candidate, and Java pairs the wrong lines
Korean `bottom_white`: candidates were `MINISTRYOFFOREIGNAFFAIRS`, line 1, line 2. Java used the first two, so the real line 2 was ignored.

### C. Java gets both correct lines but returns no MRZ fields
Korean `landscape_grey`: `mrz.rawLines` holds the correct line 1 and line 2, both 46 characters. Even so, surname, nationality, date of birth, gender and expiry are all null, and the reasons are `MISSING_REQUIRED_FIELD,MRZ_LENGTH_MISMATCH`. An earlier report said the first 28 characters are parsed best-effort. Find out why that does not happen here. Possible causes to check: line 1 also being 46 characters, and `K0R` not being corrected to `KOR`.

### D. A good line 2 is thrown away when line 1 is missing
Austrian `center_white_portrait`, `rot_minus4_dark`, `rot_plus4_grey`: the only candidate is line 2, and `mrz` is null. Its first 28 characters are correct and its first three check digits are valid:

    AP12345673AUT0012315F3311307

### E. A printed label is returned as the surname
Austrian `center_white_portrait`: `lastName` is `6.STAATSANGEHONGKEIUNATIO`, which is the nationality label. No reason code points to the name.

### F. Not yet understood: investigate before changing anything
- In the three Austrian frames in D, no line 1 appears among the MRZ-like OCR lines. Print ALL raw OCR lines and boxes. Was line 1 not detected, misread, split, or filtered out?
- `austria small_in_frame_white`, `austria top_left_grey` and `korea small_in_frame_white` return 422 with no debug data. Call the Python service directly and show all lines and candidates.

## Required behaviour

1. Find line 2 by its structure, anywhere in the image. Normalise case and spaces, then test the start of the line:

       ^[A-Z0-9<]{9}[0-9O][A-Z0-9<]{3}[0-9O]{6}[0-9O][MFX<][0-9O]{6}[0-9O]

   This is a starting point. If digit positions need more OCR confusions (such as `I`, `B`, `S`), add them with tests. Do not require `<`, a minimum position, or exactly 44 characters.
2. Find line 1 relative to line 2: directly above it, roughly parallel, overlapping horizontally, starting with `P`. Allow for tilt. Use position in the frame only to break ties. Do not require a minimum length that short OCR reads would fail.
3. Join fragments on the same baseline before testing, because long `<` runs are sometimes split into separate boxes.
4. Java must choose the pair by structure, never by taking the first two candidates.
5. Apply corrections by field type: letters only in the nationality positions (`K0R` to `KOR`), digits only in date and check-digit positions. Keep the existing rules for corrected values. Do not change `0`/`O` in the document number unless its check digit confirms it.
6. If line 2 is valid but line 1 is missing, still parse line 2. Take the name from the visual zone only. The result is `REVIEW_REQUIRED` at best, never `ACCEPTED`, with a reason that says MRZ line 1 is missing.
7. If a line is longer or shorter than 44, still parse the first 28 characters of line 2, and report the existing length and checksum reasons.
8. A visual-zone name must never be a field label. Reject values that match known labels (fuzzy) or contain digits. Return null with a reason instead.
9. Keep the split of duties: Python does recognition and candidates only; Java does all interpretation.

Do not change the policy for when `REJECTED` is returned. That is being decided separately.

## Tests to add

- Python: Korean line 2 without `<`, at top, centre and bottom; `MINISTRYOFFOREIGNAFFAIRS` is not accepted as a line 2; split line joined; tilt of +4 and -4 degrees.
- Java: three candidates with one distractor; both lines 46 characters; `K0R`; line 2 only; label text as surname; line 1 of 22 and 23 characters.
- Regression: no-MRZ page, `blank.png` and `not_a_document.png` are still refused with 422.

## Acceptance

Rebuild both containers, then run:

    python3 mrz-diagnosis/mrz_diag.py mrz-diagnosis/images/*.png
    python3 mrz-diagnosis/mrz_diag.py layout-variants/variants/*.png

| Images | Expected |
|---|---|
| Malaysian variants (7), `type_*` controls (6) | `ACCEPTED`, fields unchanged |
| `no_mrz` controls (2) | 422 |
| Korean, where OCR reads line 2 | `REVIEW_REQUIRED` with `MRZ_CHECKSUM_FAILED`; `M123A4567`, `KOR`, 1987-02-01, F, 2030-08-15, HONG, GILSOON |
| Austrian, both lines read | `ACCEPTED`; `AP1234567`, `AUT`, 2000-12-31, F, 2033-11-30, SPECIMEN, MARIA |
| Austrian, only line 2 read | `REVIEW_REQUIRED`, same line 2 fields, surname `SPECIMEN` or null, never a label |
| The three 422 images | Explained from raw OCR first. If line 2 is read, the matching row above applies |

If a different reason remains (for example `FIELD_DISCREPANCY` on Austrian `bottom_white`), explain it. Do not loosen a check just to reach `ACCEPTED`.

## Report

1. Cause of A to F, with file and line.
2. Tests failing before and passing after.
3. Full output of both acceptance commands.
4. Full JUnit and pytest totals: passed, failed, skipped, deselected.
5. Any field, status or reason that changed on the existing samples.
6. Why Austrian `landscape_grey` is `ACCEPTED` with a 42-character line 2 and no length reason, while a 46-character line gets `MRZ_LENGTH_MISMATCH`.

Then STOP.