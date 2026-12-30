# Phase 6: Complete Docker Deployment

Prerequisite: Phase 3, 3b and 3c approved and committed. Phases 4 and 5 are postponed by the user and are NOT required. Do not add Gemini or any other external provider in this phase. No ID image may leave the two containers.

Work in two parts. STOP for approval after each part.

## Part A: deployment

### Deliverables
Root `docker-compose.yml`, deployment scripts, `.env.example`, documentation, HTTP examples or Postman collection, final README.

### Requirements
1. Java (Tomcat 9 WAR) and Python containers on an internal network. Java reaches Python at `http://paddleocr:8000`, never localhost. Port 8000 is not published to the host.
2. Persistent PaddleOCR model volume. Document the provisioning step for offline use, and prove it: start the stack with no internet access and extract one sample.
3. Health checks (interval 30s, timeout 10s, retries 5, start_period 60s, adjusted by measurement). `depends_on` with `condition: service_healthy`. Java must also tolerate PaddleOCR starting late or restarting.
4. Restart policies and environment-based configuration. Secrets only through the environment or secret files.
5. **Memory:** set a memory limit AND a matching JVM heap limit for the Java container (it has no limit today). Keep the OCR limit at 3 GiB and `rec_batch_num=1`. State the minimum host memory. The measured OCR peak so far is 1.5 GiB.
6. **Token fail-fast:** the stack must refuse to start when `DOCUMENT_API_TOKEN` or `PADDLEOCR_API_TOKEN` is empty, with a clear message (`${VAR:?message}` or a startup check). `.env.example` has placeholders only. Document token rotation.
7. **CPU architecture:** all testing so far ran on arm64 (Apple Silicon). Document which images and paddlepaddle versions are used on arm64 and amd64. Do not claim amd64 works until the full checks have run on an amd64 machine; OCR results can differ between the two.
8. **HTTPS:** document that traffic from QikRes to the Java API must be encrypted when it leaves the host, and give one reverse-proxy example.
9. The production images and `docker-compose.yml` must not contain `tools/`, test images, sample documents or debug settings. `DOCUMENT_INCLUDE_DEBUG` is false.
10. Documentation: Java API, Python API, configuration, Docker deployment, development setup, testing, troubleshooting, architecture, CPU and GPU notes.
11. **QikRes integration guide.** QikRes is a guest self-service portal: the guest, not staff, sees the result. Document the response model, every reason code, and these rules:
    - Show the hotel's privacy notice before the camera opens. Offer manual entry to guests who do not want to scan.
    - Follow `guestAction` (see `docs/phase3c.md`). Do not ask for a new photo for every `REVIEW_REQUIRED`.
    - The guest must confirm the details before they are saved, also when the status is `ACCEPTED`.
    - After 3 failed photos, let the guest enter the details. Never leave a guest in a loop.
    - Store which fields the guest changed. Changed or manually entered details need a check of the physical document at arrival.
    - The service reads documents. It does not prove that a document is genuine or belongs to the guest.
    - Do not log responses or keep images longer than needed.
    - Call the Java API from the QikRes server, never from the guest's browser, so the API token is not exposed.

STOP after Part A with a report.

## Part B: load and limits

1. Measure 1, 2, 4, 8 and 12 simultaneous requests: success count, slowest and median time, OCR memory peak from `/sys/fs/cgroup/memory.peak`, restarts.
2. Today about 8 simultaneous requests can reach the 15 s timeout. Propose a bounded queue that returns a clear "busy, retry" error instead of letting requests time out. Show the proposal and numbers first. Implement only after approval.
3. Test images that could use too much memory: one very wide thin text line, hundreds of small text lines, and an image at the maximum allowed size. Report the peak for each. If memory is not bounded, propose a limit.

STOP after Part B with a report.

## End-to-end verification (record actual output)
Build both images; start the stack; health statuses; Java-to-Python networking; passport and MyKad samples (synthetic only); invalid image; PaddleOCR stopped then restarted; timeout; missing tokens refuse to start; offline start; temp files cleaned up; no personal data in logs (search the logs to prove it).

Also run, against the Phase 6 stack:

    python3 tools/phase3_checks.py --with-restart
    python3 tools/mrz-holdout/run_holdout.py
    python3 tools/mykad-names/run_mykad.py

Results must match Phase 3: 21 pass; 13 OK / 4 WEAK / 0 FAIL; 18 OK / 6 WEAK / 0 FAIL. If a script expects the old compose file or container names, update the script, not the check. Do not tune the code to these images.

## Finish
Update `IMPLEMENTATION_STATUS.md` and README with actual results and remaining issues. Mark anything not run as "not verified". Do not commit. Report and STOP.
