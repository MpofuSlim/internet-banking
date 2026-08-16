# Release Runbook — 1.2.4

Branch: **`release/1.2.4`** (cut from `develop`) · legacy `-RELEASE` flow · online-banking ONLY —
depends on core **`1.4.3`** (unchanged from 1.2.3; no core or trustlink release in this cut).

**One change:** batch dispatch parallelism. Bulk-debit children and wallet-sourced batch entries
no longer serialize by source account (they never debit a customer bank row at dispatch); bank-sourced
INDIVIDUAL entries keep the one-at-a-time deadlock guard from 1.2.3's `b9fce156`. Live-QA'd on the
local stack 16 Aug 2026 (serial vs parallel proven from poller thread logs; outcomes identical).

## Deploy

- [ ] **No SQL, no config, no schema change, no cross-service ordering.** Deploy the build; done.
- [ ] Expected to deploy together with (or after) **1.2.3** — see `release-1.2.3-runbook.md` for
      that release's SQL/grants/toggles; nothing here changes that list.
- [ ] ⚠ **Rolling deploy:** an old node still dispatches with its own grouping until replaced —
      both 1.2.3's serialization guarantee and 1.2.4's parallelism only fully hold once the last
      old node is gone. Also note the batch dispatch `FencedLock` has no lease: a hard-killed node
      mid-cycle stalls batch dispatch cluster-wide ~60 s (money-safe; rows park in PROCESSING).

## Verify after deploy

- [ ] A bulk-debit batch's children dispatch across multiple `batch-processor-*` threads in the
      logs within one poller cycle; an INDIVIDUAL single-source batch stays on one thread.

## Rollback

- [ ] `1.2.4 → 1.2.3`: safe, one-version revert; behaviour returns to fully-serialized dispatch.
