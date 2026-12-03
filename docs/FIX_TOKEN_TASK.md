# Follow-up fix: API token wiring (Phase 1/2 patch)

Read AGENTS.md first. Scope: this task only. Do NOT start Phase 3.

## Findings from manual testing
1. `ApiTokenService` skips auth when `DOCUMENT_API_TOKEN` is empty, and the running dev container had no token set, so the Java API was open.
2. `docker-compose.dev.yml` does not pass `DOCUMENT_API_TOKEN` / `PADDLEOCR_API_TOKEN` to the containers.
3. The Python service does not appear to validate any token.
4. `UNAUTHORIZED` is used in code but is missing from the documented error list (now added to AGENTS.md).
5. Token comparison uses `String.equals`, not a constant-time comparison.

## Tasks
1. Compose: pass `DOCUMENT_API_TOKEN` to document-service and `PADDLEOCR_API_TOKEN` to both services, read from a git-ignored `.env`. Create `.env.example` (placeholders only). Ensure `.env` is in `.gitignore`. Confirm port 8000 is not published to the host (or document why).
2. Python: require `X-API-Token` matching `PADDLEOCR_API_TOKEN` on `POST /api/v1/ocr/extract`, constant-time compare (`hmac.compare_digest`), structured 401 with code `UNAUTHORIZED`. `/health` stays open. Empty variable = auth disabled with a startup warning.
3. Java: switch comparison to `MessageDigest.isEqual` on bytes. Keep both `X-API-Token` and `Authorization: Bearer` support. Keep `/api/v1/health` open.
4. Add unit tests for both services (no token, wrong, correct, Bearer on Java, empty config, health open).
5. Update docs/READMEs and IMPLEMENTATION_STATUS.md.

## Verify (run for real, report actual output)
With `.env` containing `DOCUMENT_API_TOKEN=test-secret-123` and `PADDLEOCR_API_TOKEN=test-internal-456`:
- `docker compose -f docker-compose.dev.yml up -d --build --force-recreate`, both containers healthy
- Java: no token 401, wrong token 401, correct `X-API-Token` 200, correct Bearer 200, `/api/v1/health` 200 without token
- Python direct: no token 401, correct token 200, `/health` 200 without token
- Full extract request through Java returns OCR output (proves the internal token works)
- Run `mvn test` and `pytest`; paste summaries
- Confirm logs and error responses never contain token values

Then STOP and report. Do not start Phase 3.
