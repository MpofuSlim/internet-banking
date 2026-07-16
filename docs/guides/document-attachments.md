# Document Attachments

**Last Updated:** July 2026

Unified subsystem for user-uploaded documents (invoice supporting docs, telegraphic-transfer KYC packs, future POP / response uploads). One owner-agnostic API; features bind by adding an `OwnerType` enum value and a `CategoryPolicy` constant — no schema migration.

## Table of Contents

- [Why one subsystem](#why-one-subsystem)
- [Owner model](#owner-model)
- [Storage SPI](#storage-spi)
- [Upload flow](#upload-flow)
- [Validation](#validation)
- [Quotas](#quotas)
- [Configuration](#configuration)
- [Adding a new feature](#adding-a-new-feature)
- [What's deliberately not in v1](#whats-deliberately-not-in-v1)
- [Phased rollout](#phased-rollout)
- [Related documentation](#related-documentation)

## Why one subsystem

Two near-term features (Invoice Discounting, Telegraphic Transfer) need user-uploaded documents. A third (POP, KYC re-upload, BO request-for-info responses) is implied within months. Shipping per-feature solutions would force migrations the second time we say "let's just generalise it." The attachment subsystem is one place where every feature drops in.

## Owner model

`attachments` rows are bound to an owning entity polymorphically:

| Column | Notes |
|---|---|
| `owner_type` | `OwnerType`: `TRANSACTION`, `INVOICE`, `SERVICE_REQUEST`, `BENEFICIARY`, `KYC_PROFILE` |
| `owner_id` | Soft FK; service layer guards integrity |
| `category` | `AttachmentCategory`: `INVOICE`, `BILL_OF_ENTRY`, `TELEGRAPHIC_TRANSFER_SUPPORTING`, `TELEGRAPHIC_TRANSFER_RESPONSE`, `POP`, `BO_INFO_REQUEST_DOC`, `KYC_DOC`, `GENERIC` |
| `participant_id` | Tenancy filter — every client query scopes by this |

A single row owns its bytes. v1 does not dedup — re-uploading the same file creates another row. The trade-off is a few extra MB of S3 cost for a much simpler service layer (no `ref_count`, no GC orchestration on the upload path).

## Storage SPI

`StorageBackend` (`service/storage/`) abstracts the byte store:

- **`FilesystemStorageBackend`** (v1, dev / single-node UAT). Lays bytes out under `<root>/<yyyy>/<mm>/<attachment_id>.<ext>`. Year/month fanout keeps directories manageable; the `.<ext>` suffix lets admins browse without DB lookups.
- **`S3StorageBackend`** (Phase D, prod). Same key shape, `attachments/<yyyy>/<mm>/<attachment_id>.<ext>`. Pre-signed `GET` URLs for download (JVM never proxies bytes); SSE-S3 for encryption; GuardDuty Malware Protection for virus scanning.

Backend selection is driven by `attachments.backend` config (`filesystem` | `s3`) via `@ConditionalOnProperty`. Service layer is unaware of which backend is wired.

## Upload flow

Every upload goes through chunked-with-resume sessions — there is no single-shot endpoint. Same code path for a 200 KB screenshot and a 50 MB scanned contract; same UX (progress bar, retry, resume).

```
POST   /api/{client|back-office}/attachments/sessions
GET    /api/{client|back-office}/attachments/sessions/{id}
PUT    /api/{client|back-office}/attachments/sessions/{id}/chunks/{n}
POST   /api/{client|back-office}/attachments/sessions/{id}/complete
DELETE /api/{client|back-office}/attachments/sessions/{id}

GET    /api/{client|back-office}/attachments?ownerType=&ownerId=
GET    /api/{client|back-office}/attachments/{id}/download[?preview=true]
DELETE /api/{client|back-office}/attachments/{id}
```

5 MB chunks. 24 h session TTL. The filesystem (`attachments.upload.root/<sessionId>/<n>`) is the source of truth for which chunks have arrived — no DB write per chunk.

Client-side: `helper.js` exposes `uploadAttachment(file, ownerType, ownerId, category, opts)` returning a Promise. Resume markers persist in `localStorage` keyed by file fingerprint.

### Two parallel controllers, single service — deliberate

`ClientAttachmentApiController` and `BackOfficeAttachmentApiController` mirror each other. The duplication is intentional and matches the convention elsewhere in this codebase (`ClientBeneficiaryApiController` ↔ `BackOfficeBeneficiaryApiController`, `ClientTransactionApiController` ↔ `BackOfficeTransactionApiController`):

- BO and client URLs are protected by distinct Spring Security rules (`SecurityConfig`). Keeping the routes on separate controllers makes the role of each route obvious without chasing a base class.
- The **service layer is single-method** — `listFor(ownerType, ownerId, Optional<String> participantId)` and `getForDownload(attachmentId, Optional<String> participantId)`. Each controller passes the participant filter that suits its role:
  - Client: `Optional.of(WebUtil.getParticipantId())` — strict tenancy
  - Back-office: `Optional.empty()` — cross-participant
- This mirrors `AuthProfileService.getBanksByTranType(Optional<BankTranType>)` — explicit `Optional` parameter rather than method-name pairs. The controller carries the role; the service is a pure utility.

**Don't extract a shared abstract controller.** The minor controller duplication buys clarity at the security boundary; abstracting it would obscure which methods are reachable from which side.

## Validation

Layered, fail-fast:

1. **Per-policy file-size cap** — checked at session creation, before any chunk uploads.
2. **Per-policy MIME allow-list** — declared content-type checked at session creation.
3. **Magic-byte sniff** — first chunk's first 16 bytes must match the declared type (PDF / JPEG / PNG signatures). Mismatch aborts the session and purges staged chunks.
4. **Final-file size + magic-byte re-check** — once all chunks are assembled, a second sniff guards against split-payload attacks.
5. **SHA-256 hash** — computed during the assembly stream, stored on the row for integrity verification on download.

## Quotas

Per-participant total stored bytes, enforced server-side at session creation:

- Corporate: 500 MB
- Individual: 50 MB

Per-file caps and per-owner attachment counts come from `AttachmentPolicies` (`service/attachment/`). Each `(OwnerType, AttachmentCategory)` pair has its own `CategoryPolicy` constant.

## Configuration

Config-server YAML keys (`AttachmentsConfig`):

```yaml
attachments:
  backend: filesystem        # filesystem | s3
  fs:
    root: /opt/innbucks/blobs
  upload:
    root: /opt/innbucks/uploads
```

`AttachmentsConfig` runs a `@PostConstruct` writable-path check and warns at startup if either root isn't writable — surfaces silent path defaults on a fresh dev box.

Other tunables (chunk size, session TTL, quota caps) live as constants in `AttachmentConstants`. The plan promotes these to config when feature variation demands it.

## Adding a new feature

To wire a new feature to the subsystem:

1. **Add an `OwnerType` enum value** if the feature owns its own entity type, or reuse an existing one.
2. **Add a `CategoryPolicy` constant** in `AttachmentPolicies` keyed on `(OwnerType, AttachmentCategory)` — sets per-file size cap, allowed MIME types, count limits.
3. **In the feature's service**, after the owning entity is committed, no service-side work is needed — the client uploads directly via the generic API with `ownerType` + `ownerId`.
4. **Render attachments on the feature's details page** by calling `GET /api/client/attachments?ownerType=...&ownerId=...` and displaying with Preview / Download buttons.

No new endpoint, no new schema, no new storage path.

## What's deliberately not in v1

| Capability | Status | Reason |
|---|---|---|
| Dedup via separate `file_blobs` table | Deferred | Disk is cheap at expected volumes; split-table is a schema-only migration when needed |
| In-app AV scanner (ClamAV) | Deferred | GuardDuty for S3 in prod (Phase D); FS is dev-only |
| Versioning (`supersedes_id`) | Deferred | No feature needs it day 1 |
| Audit trail in dedicated DB table | Deferred | `AttachmentAccessLogger` writes structured INFO lines; promote to DB when an auditor asks |
| YAML-driven per-feature policy | Deferred | Three policies (invoice, TT supporting, TT response) hard-coded; YAML earns its place when a policy needs to vary per environment |
| `ref_count` GC + `AttachmentRetentionJob` | Deferred | Soft-delete plus retention-on-paper is fine until storage cost or compliance asks |
| Direct browser-to-S3 chunked upload | Deferred | Chunked-via-our-server handles large files + flaky links with full validation |

## Phased rollout

- **Phase A** ✓ — Core subsystem: entities, repos, SPI, `FilesystemStorageBackend`, `AttachmentService`, generic controllers, JS helper, cleanup job. **51 tests** across the five attachment test classes (`AttachmentServiceImplTest` 21, `ClientAttachmentApiControllerTest` 10, `BackOfficeAttachmentApiControllerTest` 7, `MagicByteSnifferTest` 7, `AttachmentRepositoryTest` 6) — counted July 2026.
- **Phase B** ✓ — Telegraphic Transfer binding: `TELEGRAPHIC_TRANSFER_SUPPORTING` and `TELEGRAPHIC_TRANSFER_RESPONSE` policies active on `OwnerType.TRANSACTION`; TT details page lists + downloads via the generic endpoints.
- **Phase C** — Invoice Discounting binding: `Invoice.documentPath`/`documentName` columns dropped; invoice form chained to chunked upload after creation; client + BO details pages render attachments. **Not on `develop`** — there is no `Invoice` entity here; invoice discounting lives on its feature branch. The `(INVOICE, INVOICE)` policy constant is already in `AttachmentPolicies`, waiting for it.
- **Phase D** — Production hardening: `S3StorageBackend` with SSE-S3 + GuardDuty tag-read; AWS SDK dep added to `pom.xml`; bucket policy denies unencrypted `PutObject`; admin UI for participant quota usage.
- **Phase E** (optional) — KMS envelope encryption, direct-to-S3 for >25 MB files, versioning UI, BO bulk-zip download.

## Related documentation

- [Architecture](architecture.md) — overall application design
- [Security](security.md) — auth, RBAC, 2FA
- [Data Model](data-model.md) — schema reference
