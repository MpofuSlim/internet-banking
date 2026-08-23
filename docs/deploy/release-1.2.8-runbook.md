# Release Runbook — 1.2.8 (production goes 1.2.6 or 1.2.7 → 1.2.8)

Production has run **1.2.6 since 2026-08-18 night**; if 1.2.7 has not been deployed by the
time this ships, deploy 1.2.8 directly and work `release-1.2.7-runbook.md` §0–§3 as part of
§0 below — every step there is idempotent. Legacy `-RELEASE` flow · **No Flyway/Liquibase** —
schema moves via Hibernate `ddl-auto=update` on boot plus the enum-CHECK reconciler, **which
is exactly why §2 exists: ddl-auto never alters an EXISTING column's type.** Per house rule
this runbook does not open DB connections; all SQL is handed to whoever owns the database.

**Single-service deploy.** 1.2.8 builds against the same **core `1.4.5`** and talks to the
same **trustlink-integration `1.1.2`** as 1.2.6/1.2.7 — no companion deploys.

## 0. Pre-deploy check — the 1.2.7 line

- [ ] If the target still runs 1.2.6: complete `release-1.2.7-runbook.md` first — its §0
      debt chain, §2 dev/UAT TT migration, and §3 grants. The one-file option
      `docs/db/release-1.2.7-consolidated.sql` covers all its SQL and is safe to re-run.
- [ ] If the target runs 1.2.7: confirm its §3 grants were actually applied
      (`stp-messages-export-role-grant.sql`, `stp-repair-initiate-officer-grant.sql`).

## 1. What's in 1.2.8

- **String-list columns widened to text (NEEDS §2 SQL on every existing environment).**
  Fixes the 2026-08-19 production incident: a cash instruction with 10 notification emails
  overflowed `varchar(255)` and failed its INSERT at the final step. The same ceiling sat
  under `approved_by`/`rejected_by` on transfers, batches, beneficiaries, standing orders,
  invoices and cash requests — seven approvals' worth of user ids already exceeds it. The
  entity change only helps environments whose schema is created fresh; **existing
  environments stay on varchar(255) until §2 runs.**
- **Row-specific CSV upload errors (LIVE on deploy).** Batch payment and cash instruction
  uploads with shifted/mistyped columns now name the offending row and value instead of
  "file format is not recognized".
- **STP repair officer-initiate seeded (no action if 1.2.7 §3 was done).**
  `SeededRole.OPERATIONS_OFFICER` now carries `STP_MESSAGE_REPAIR_INITIATE` for environments
  seeded fresh on 1.2.8+; existing environments got it from the 1.2.7 §3 grant. Role seeding
  never updates an existing role — the grant script is the only path on a live environment.
- **Error-page and lost-message fixes (LIVE, no action).** Unlinked account details/statement
  and a stale-session transfer page no longer 500 (both bail to the accounts list); six
  "not found" messages that were written to a flash key the layout never displayed now show
  as toasts.
- **Quieter logs (no action).** Invalid client IPs and bean-validation refusals log at WARN
  without stack traces; no security-relevant event changed level.

## 2. SQL — REQUIRED, every existing environment (dev, UAT, prod)

- [ ] `docs/db/widen-string-list-columns.sql` — 16 `ALTER … TYPE text` statements across 7
      tables. Idempotent, metadata-only (no rewrite); each ALTER takes a brief
      ACCESS EXCLUSIVE lock and the script sets `lock_timeout = '5s'`, so avoid a
      long-report window on `transactions`/`batches` and simply re-run if an ALTER times
      out. Can run before OR after the deploy — sooner is better, since the varchar
      ceiling is live TODAY on 1.2.6/1.2.7.
      **Prod note:** only `service_requests.notification_emails` was hand-widened there
      (2026-08-21); the other 15 columns still carry the ceiling.
      Verify with the query at the foot of the script — every row must say `text`.

## 3. Deploy + boot

- [ ] Deploy online-banking `1.2.8`, restart.
- [ ] Boot: no new columns, no new permissions, no new system settings; the enum reconciler
      runs as always (**no enum SQL — never hand-write it in this repo**). The entity
      `columnDefinition = "text"` declarations are inert on an existing schema — §2 is the
      real change.

## 4. Post-deploy verification

- [ ] **Widening smoke (the incident scenario):** initiate a cash instruction with 10+
      notification email addresses — it saves and completes approval without "value too
      long". Only meaningful AFTER §2.
- [ ] **CSV row errors:** upload a batch file with a shifted column — the refusal names the
      row and the bad value.
- [ ] **Repair maker-checker (if newly granted):** an operations OFFICER can raise an STP
      repair; the same user cannot approve it; a supervisor sees the current-vs-proposed
      comparison and approves with 2FA.
- [ ] **Not-found toast:** open a back-office user/batch details URL with a junk id — you
      land back on the list with a visible "not found" notification, not a silent bounce.

## 5. Rollback (1.2.8 → previous build)

- 1.2.8 seeds nothing: no new permissions, settings or columns. Redeploy the previous build
  — no SQL to reverse.
- **Leave the §2 widening in place.** varchar→text is compatible with every earlier build
  (the app never depended on the 255 limit — it was only ever an accidental ceiling), and
  narrowing back would fail on any row that has since grown past 255 characters.
