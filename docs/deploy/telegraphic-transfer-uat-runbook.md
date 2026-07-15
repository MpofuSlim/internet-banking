# Telegraphic Transfer — UAT Deploy Runbook

Deploy steps for standing up the Telegraphic Transfer (international SWIFT wire) feature on a
**separate UAT server**. Deployed from the `merge/telegraphic-transfer` develop merge (1.1.5
baseline; invoice discounting carry-over stripped — it ships separately).

> **What TT does (and does NOT do):** the portal digitises the paper TT application and the
> back-office review/approval workflow. It **never moves funds** — `processApprovedTransaction`
> and `BackOfficeTelegraphicTransferService.approve` set status only (no core-banking debit, no
> Veengu). Debit / FX / SWIFT settlement is done offline by International Banking / Treasury.
> "Bank Approved" = authorised, **not settled**.

---

## 0. Prerequisites / assumptions

- The UAT DB is already at the **1.1.4** baseline (1.1.5 added no DB deltas). If the UAT DB is on
  an older release, run the deltas in `docs/deploy/release-1.1.4-runbook.md` **first** — they are
  not repeated here.
- This build does **NOT** carry Invoice Discounting — the IDC carry-over from the shared branch
  history was stripped in the develop merge; IDC ships separately from `feature/invoice-discounting`.
  The constraint script below still pre-admits the `INVOICE_DISCOUNTING_*` values in the
  `permissions.name` CHECK (harmless — no rows use them until IDC lands) and still purges retired
  `CREDIT_*` rows if an old feature build left any.
- PostgreSQL, Hibernate `ddl-auto=update` (no Flyway/Liquibase) — new tables self-create on boot;
  enum CHECK constraints self-heal via `EnumCheckConstraintReconciler` at startup.
- You can run SQL against the UAT DB (via the DB console — **not** from this repo/agent). The
  IntelliJ/pgAdmin console chokes on `DO $$ … $$` blocks in some setups; the constraint script uses
  them deliberately. If the console refuses, run each statement via `psql`.

---

## 1. Pre-boot DB steps — run BEFORE the new build starts

> ⚠️ **SUPERSEDED BY RELEASE 1.1.6.** Telegraphic Transfer has now **shipped** (tag `1.1.6`), which
> invalidates the two SQL steps this section used to carry. **Both scripts have been DELETED** —
> `telegraphic-transfer-constraints.sql` (it aborted on any database that already had the
> `DEPARTMENTS_*` permission rows, and was redundant anyway — `EnumCheckConstraintReconciler` rebuilds
> every enum CHECK from its enum at boot, widen-only) and `telegraphic-transfer-rename.sql` (it does
> `DROP TABLE telegraphic_transfer_requests` + `DELETE FROM attachments …`; harmless when TT had never
> shipped, **destructive now that it has** — it would wipe live TT applications and their documents).
>
> **Neither 1a nor 1b exists any more.** The enum CHECKs self-heal at boot. If you find either script
> in an old checkout or worktree, **do not run it.**
>
> **The Round-1 release re-introduces exactly one pre-boot step — §1c PART A below**, and it is additive
> (it relaxes a NOT NULL; it drops nothing). That is the only SQL that must run before the new build
> starts.
>
> For a 1.1.6 deploy, follow **[`release-1.1.6-runbook.md`](release-1.1.6-runbook.md)**, which is the
> single consolidated checklist. TT ships **dark** behind the `TELEGRAPHIC_TRANSFER_ENABLED` system
> setting (seeded OFF by `docs/db/telegraphic-transfer-enabled-setting.sql`); its go-live checklist is
> §7a of that runbook. The config keys in §2 below are still correct.

### 1c. Round-1 feedback schema migration — `docs/db/telegraphic-transfer-round1.sql`
Required by the Round-1 changes (payment basis, beneficiary building name, per-document type).
**Additive and non-destructive** — it drops no table, deletes no row, and every statement is idempotent.
It replaces an earlier "clean slate" script that dropped the five TT-owned tables; that was defensible
while TT had never shipped, and is destructive now that 1.1.6 has released it. **That script has been
deleted — if you find a copy in an old worktree, do not run it.**

Most of the release needs no SQL at all: the three nullable columns are added by ddl-auto, and the enum
CHECKs for the new `PaymentBasis` / document-type values are rebuilt at boot by
`EnumCheckConstraintReconciler`. Two things it cannot do for us:

- **PART A — run BEFORE the new build boots.** `payment_type` must become nullable, because a
  credit-terms wire carries no full/part split. ddl-auto adds and widens columns but **never drops a
  NOT NULL**, so without this the database keeps enforcing the old rule and the first credit-terms
  transfer a client submits fails to insert. Safe to run against the old build while it is still
  serving — relaxing a constraint cannot break code that was already satisfying it.
- **PART B — run AFTER the new build's first boot.** `payment_basis` is NOT NULL, so the entity carries
  `@ColumnDefault('ADVANCE_PAYMENT')` to let the ALTER succeed on a table that already holds wires. Every
  request captured before this release therefore lands on ADVANCE_PAYMENT; those that are really credit
  terms (they carry a Bill of Entry number) are relabelled by PART B. It cannot run with PART A because
  the column does not exist until ddl-auto has added it.

Run STEP 0 first: if it reports `tt_count = 0` (a fresh environment, or one where TT was never switched
on) both parts are harmless no-ops and there is nothing to correct. Verify with the STEP C queries after
PART B. **No telegraphic transfer, document or review is deleted — International Banking keep their
Round-1 test requests.**

---

## 2. Config-server keys

The properties were de-abbreviated `tt-*` → `telegraphic-transfer-*`. Set these in the UAT
config-server profile for `online-banking`:

| Key | Default (in code) | UAT action |
|-----|-------------------|------------|
| `telegraphic-transfer-notifications-enabled` | `true` | leave `true` |
| `telegraphic-transfer-notification-recipients` | *(empty)* | **MUST set** — International Banking mailbox(es). Empty = submission/respond emails silently skipped (WARN log only). |
| `telegraphic-transfer-notification-cc-recipients` | *(empty)* | optional cc |
| `telegraphic-transfer-supported-currencies` | `USD, GBP, EUR, ZAR` | set the currencies UAT should offer |
| `telegraphic-transfer-purpose-codes` | *(empty)* | optional; populate if testing purpose-code dropdown |

> Remove any old `tt-*` keys so they don't linger.

⚠️ **TIERED clients:** every enabled currency a **TIERED**-auth client will transact in must have
**approval tiers configured for that currency**, or client authorisation fails at the last step with
`Approval tiers not configured for currency: <X>`. Either (a) configure tiers for each enabled
currency, or (b) UAT-test TT with a SIMPLE/BASIC/EXTENDED client, or (c) restrict
`telegraphic-transfer-supported-currencies` to currencies that have tiers.

---

## 3. Boot the TT build

Start `online-banking` (with config-server + discovery up). On first boot:
- ddl-auto creates `telegraphic_transfer_requests`, `international_banks`, `back_office_reviews`,
  `back_office_review_events`.
- `EnumCheckConstraintReconciler` rebuilds enum CHECKs (extended_type, permissions.name, attachment
  category) from the code enums.
- `AppConfig.setUpPermissions()` seeds the granular permissions; the **International Banking
  Officer / Supervisor** seeded roles are composed from them.

Confirm a clean boot (no `violates check constraint permissions_name_check`).

---

## 4. Post-boot DB steps — run AFTER first boot

### 4a. Seed the bank directory — `.claude-qa/seed-international-banks.sql`
`international_banks` is empty on create and there is **no admin upload endpoint** (`importCsv` has
no controller). The beneficiary/intermediary bank pickers are remote-search-only, so **an empty
table makes the wizard unusable.** Run the seed (idempotent, `ON CONFLICT` skips dupes).
- The QA seed is a starter set (~16 major banks) suitable for UAT. For a production bank list,
  supply the real directory as a CSV-derived `INSERT … ON CONFLICT` in the same shape.

### 4b. Review optimistic-lock backfill — `docs/db/back-office-review-optimistic-lock.sql`
**Only if `back_office_reviews` already had rows before this deploy** (a UAT DB that previously ran
IDC or an old TT branch). ddl-auto ALTER-ADDs `version` as NULL on existing rows, which breaks every
subsequent review write until backfilled to `0`. On a fresh table (version in the initial CREATE)
this is a no-op — safe to run either way.

---

## 5. Roles & test users

Assign via **Admin → Users** (or Roles admin UI):
- **Two DISTINCT back-office users** for maker-checker:
  - User A → **International Banking Officer** (VIEW + PROCESS)
  - User B → **International Banking Supervisor** (VIEW + PROCESS + APPROVE)
  - They must be different people — the same user cannot both process and approve one request.
- At least one **client** user who can initiate transfers (note the TIERED-currency caveat in §2).
- Optionally a back-office user WITHOUT any `TELEGRAPHIC_TRANSFER_*` authority to confirm the
  feature is hidden / 403 for unauthorised roles.

Route reference:
- Client entry: sidebar **Transfers → Telegraphic Transfer** → `/transfer/telegraphic`
- Back office queue: sidebar → `/back-office/transactions/telegraphic-transfer`

---

## 6. UAT smoke checklist

1. **Client submit** — client opens Telegraphic Transfer, completes the 5-step wizard (source acct,
   beneficiary + structured address, beneficiary bank search → SWIFT auto-fill, ≥1 supporting doc,
   summary), authorises (2FA if applicable). Expect success "submitted for processing" and the tx in
   the client list with badge **SUBMITTED FOR PROCESSING**.
2. **Client detail** — TT rows render, docs card lists the upload, "Processing Status" timeline shows.
3. **BO queue (Officer)** — request appears with its **amount + destination currency + age** in the
   list; the **status dropdown + date-range** filter the list (same range scopes the CSV);
   open details — timeline + docs visible, **actions stay in view while scrolling**, and the
   **copy buttons** on SWIFT / IBAN / reference work; **Download Application (PDF)** returns
   `application/pdf`; **Process**.
4. **Maker-checker negative** — as the SAME officer, attempt **Approve** → blocked ("You processed
   this request and cannot also approve it").
5. **BO approve (Supervisor)** — different user approves → status **APPROVED / Bank Approved**;
   client list + detail both read **BANK APPROVED**.
6. **Reject path** — second TT: Supervisor rejects with a mandatory reason; client sees rejected.
7. **Request-info loop** — BO requests info → client responds (message + file) → back to processing;
   BO sees the note + response doc.
8. **PDFs** — client downloads **Application** PDF (any TT) and **Advice** PDF (COMPLETED only); both
   return `application/pdf`. Non-TT tx must 400 on these endpoints.
9. **CSV export** — BO date-range download returns the report; >92-day range is rejected.
10. **RBAC** — the unauthorised back-office user gets no sidebar entry and 403 on the API/page.
11. **Emails** — with recipients configured, confirm International Banking receives submit/approve/
    reject/request-info notifications.

---

## 7. Rollback

- The feature is **additive** — no existing columns/tables are dropped or altered destructively
  (only new tables + widened enum CHECKs + retired-row purge). Rolling the app back to the prior
  build leaves the new tables/columns unused and harmless.
- The purged `ROLE_BACK_OFFICE_TT_*` / `CREDIT_*` permission rows (§1a STEP 2a) are dead in the
  granular model and are re-seeded as roles on boot; no restore needed.
- If a UAT user was sitting directly on a purged permission, re-assign the matching seeded role.

---

## 8. Known gaps carried into UAT (not blockers, flag to business)

- No admin CSV upload for the bank directory yet — seeded via SQL (§4a).
- No saved international beneficiary / repeat-wire; no client withdraw once approved; no balance/limit
  check at initiate (TT bypasses core debit by design); TT not shown in core-sourced account
  statements. See the feature sign-off / review notes for the full parity backlog.
