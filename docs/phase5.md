# Phase 5: Other Providers

Prerequisite: Phase 4 approved. Each provider is an independently configured module.

## Providers
Google Document AI, Azure Document Intelligence, AWS Textract, Commercial ID provider.

## Requirements per provider
- Implements `DocumentExtractionProvider`, maps into `ProviderExtractionResult`.
- Config via properties and environment variables (`*.enabled=false` by default); credential handling; request/response mapping.
- When not configured, return explicit `PROVIDER_NOT_CONFIGURED`.
- Appears in `GET /api/v1/providers` with accurate status.
- Documentation of its implementation status.

## Rules
- Mark a provider **operational only after a real integration test** with real credentials. Mocked tests give "implemented, untested against live service".
- Keep dependencies Java 8 compatible (check SDK requirements, e.g. AWS and Google SDK versions that still support Java 8; prefer plain REST if an SDK does not).
- Do not invent API shapes. Read the provider's current documentation; state any assumption.
- Support country- and document-type-based routing and the configurable provider chain (`document.provider.chain=...`).

## Tests
Mapping tests with recorded or hand-written sample responses, not-configured behavior, routing and chain tests.

## Finish
Update status files and README provider table honestly. Report and STOP.
