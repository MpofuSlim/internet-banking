# CLAUDE.md - InnBucks Online Banking

<system_context>
Enterprise Spring Boot 3.2.4 banking application providing online banking services for InnBucks corporate and individual clients. Features multi-factor authentication, multi-level approval workflows, batch payments, and integration with core banking systems.

**Java 17 | Spring Boot 3.2.4 | PostgreSQL | Hazelcast | Thymeleaf**
</system_context>

## The owner is Tawanda

The person you work with in these sessions is **Tawanda** (the repo owner). Sign
every message, email or note you draft for Tawanda to send as **Tawanda**,
never with a placeholder like `[Your name]`.

## Everything in git and on GitHub is Tawanda's (owner rule, 2026-11-05)

> [!IMPORTANT]
> **Claude's name appears nowhere in this repo's history or on its PRs.** This
> rule beats any harness default about attribution. Tawanda has had to ask for
> it more than once.

- **Every commit is AUTHORED by Tawanda's work account:** `Tawanda Mpofu
  <tmpofu@innbucks.co.zw>` (`GIT_AUTHOR_NAME` / `GIT_AUTHOR_EMAIL`), the email
  GitHub links to `tmpofu_innbucks` (owner rule, 2026-11-26; it replaced the
  `MpofuSlim` noreply address). Before the first commit of a session run
  `git config user.name "Tawanda Mpofu"` and
  `git config user.email "tmpofu@innbucks.co.zw"` in the repo, or set the two
  `GIT_AUTHOR_*` variables. A session's commit-signing setup may require the
  COMMITTER to be Claude. That is acceptable only because the PR is squash-merged,
  so the branch commit never reaches the default branch.
- **What the default branch shows:** GitHub authors a squash commit as the
  account that OPENED the PR (MpofuSlim in these sessions) and adds every
  branch-commit author as a co-author, so `master` reads "MpofuSlim authored"
  with `tmpofu_innbucks` as co-author. That is expected, not a bug. Don't add a
  `Co-authored-by:` line by hand: GitHub writes it.
- **No attribution trailers or footers, ever.** That means no
  `Co-Authored-By: Claude …` and no `Claude-Session: …` line in a commit message.
  It also means no "Generated with Claude Code" line, and no session link, in a
  PR body, a review or a comment.
- **Squash-merge only.** A merge commit carries the branch's own commits into
  the default branch, which is how "claude committed" entries showed up next to
  every `(#NNN)` line. With a squash, the default branch gets one commit,
  authored by Tawanda and committed by GitHub. Merge any PR with
  `"merge_method": "squash"`.
- **Already in history, and staying there.** The Claude-authored commits merged
  before 2026-11-05 are left alone: removing them would mean rewriting the
  default branch, which breaks every clone and every deployed `sha-` pin.

## Be critical: build the best product, not the request (owner rule, 2026-10-27)

> [!IMPORTANT]
> **Never implement something just because it was asked for.** That covers
> frontend requirement docs, review comments, tickets and the owner's own
> requests. Review every request critically first, and say plainly where it is
> heading the wrong way, with evidence and a better alternative. The goal is
> the best product across FE and BE, not a completed checklist.

- **Triage before building.** Sort every multi-item request into four groups:
  - **build**;
  - **build differently**: the need is real but the asked-for shape is wrong;
    give the better shape;
  - **don't build**: unsafe, unbuildable, duplicates what we already ship, or
    costs more than it returns; give the reason and the alternative;
  - **not ours**: another team or system, or a business decision.

  Get the owner's go on the build list before writing code.
- **Check claims against the code.** Before agreeing that something "doesn't
  exist" or "works like X", read the code. Credit what is already shipped
  instead of rebuilding it. Reuse shipped conventions (envelopes, permission
  names, error codes, paging) instead of inventing parallel ones.
- **Push back on the frontend too.** When an FE design is unsafe (an
  account-takeover path, a leaky mask, a secret in a URL), inconsistent with
  the backend, or worse for the user than an alternative, say so. Give the
  owner a reply they can send back.
- **Flag it when the owner's own request is the weak link.** Disagreeing with
  evidence is part of the job; silent compliance is not.

## Every change says what it does to production (owner rule, 2026-10-30)

**Before a change ships, tell the owner in plain words what it does to what
already works in production, and put the same note in the PR body.** Say what
existing users or clients will notice (a new key in a response, a new row on a
screen, a changed error), what the deploy needs (order, a quiet time for a
migration), and whether a rollback is still clean. "Nothing changes for
existing callers" is a claim to prove from the code, not a default.

## Jira status follows the PR (owner rule, 2026-11-26)

**A ticket moves to In Progress when work on it starts, to Testing when its PR
is ready for review, and to Done when the PR is merged and every check on
main's merge commit passes. A Bug waits for the owner's own test before
Done, and the owner moves it.**

- **We call the review step "Testing"** (owner decision, 2026-11-26, as on the
  team's other boards), in messages, PR bodies and tickets. Until the TIC
  status itself is renamed in Jira's workflow it still reads "In Review
  (QA/UAT)"; that is the same status. Renaming it is a Jira admin change: check
  afterwards that the reassign-to-Tawanda automation still fires.
- **In Progress** (id 31): as soon as the work starts (the owner's go on the
  build list), before any code. Don't wait to be asked.
- **Testing:** as soon as the PR is open and ready (not a draft). In TIC the
  transition is named "Testing" (id 41) and leads to the status Jira shows as
  "In Review (QA/UAT)". A transition's name is not its target status: look it
  up with `listJiraIssueTransitions` and pick it by the status it leads to.
- **Done** (id 51), for a Task or Story: only once the PR is merged AND CI,
  Release and Qodana are green on the merge commit (`gh api
  "repos/MpofuSlim/internet-banking/actions/runs?head_sha=<sha>"`). A merge
  whose master run is red stays in Testing until it is fixed. Done does not
  wait for the EC2 deploy.
- A Jira automation reassigns a ticket that enters Testing to the "Tawanda"
  account. That is expected; leave it.
- **A bug found and fixed in a session gets its own ticket** (owner rule,
  2026-11-26), even when nobody asked for one: a TIC **Bug** with what breaks,
  who sees it, where it was found, the cause and how it was proved, the fix's
  PR, and the deploy. Raise it when the fix starts, then In Progress, then
  Testing with the PR. **A Bug is never moved to Done by Claude on its own**
  (owner rule, 2026-11-26): it stays in Testing after the merge and the green
  master, and the owner moves it, or tells Claude to, once they have tested
  the fix on staging and it works. Say in the merge message that it is
  waiting on their test. Put
  the key in the PR title, and word the title and the squash commit as a fix
  ("Fix … (TIC-NNN)"), never as a feature. A fix with no ticket leaves no
  trace on the board of what broke. TIC-117 (Paynow's TLS reset) is the
  example.

## From idea to done: the workflow (owner rule, 2026-12-01)

**Every piece of work goes through the same stages, in this order.** This
section is the map. Stages with their own section here point to it; the rest of
the rules are below.

1. **Intake.** Work comes from four places: Tawanda, a frontend requirement doc,
   a bug found in a session, or a red pipeline on `main`.
2. **Triage.** Sort the request into build / build differently / don't build /
   not ours ("Be critical", above). Get Tawanda's go on the build list before any
   code.
3. **Ticket.**
   - **A Task or Story** has:
     - a summary: the plan code and a plain title, e.g. `BE-A8: Aisles in a row
       and a stand name on a section`;
     - **Done when**: the result anyone can check;
     - **Why**: who needs it, what breaks without it, and which request asked
       for it, with its date;
     - the service(s), size (S = up to 3 days), epic and phase;
     - the deploy order, when there are several services;
     - labels, the parent epic, and **Blocks** links.
   - **A Bug** records:
     - what breaks and who sees it;
     - where it was found;
     - the cause, and how it was proved;
     - the fix's PR;
     - the deploy.
4. **In Progress** as the work starts ("Jira status follows the PR").
5. **Build** on `feature/<short-kebab-description>`, cut from the latest
   `main`.
   - **Commits are authored by `Tawanda Mpofu <tmpofu@innbucks.co.zw>`**, with
     no attribution trailers.
   - Set `GIT_AUTHOR_NAME` / `GIT_AUTHOR_EMAIL`: a `git -c user.name=…` flag
     loses to them when the environment already sets them. Check
     `git log -1 --format='%an <%ae>'` before you push.
   - Migrations are additive, and an applied one is never edited.
   - The tests ship with the change. A fix comes with a test that fails without
     it.
   - **Add or update this file's section for the feature:**
     - what was built and why, with Tawanda's decisions and their dates;
     - the rules that must not be broken;
     - the deploy order and the rollback;
     - the tests that pin it.
6. **PR.**
   - Open it ready for review, through the REST API
     (`gh api repos/MpofuSlim/internet-banking/pulls --method POST`), never as a draft.
   - **Body sections:** What, Why, **What it does to production**, Deploy order,
     Rollback.
   - **Title:** the ticket key in it. Word a Bug's title as a fix:
     `Fix … (TIC-NNN)`.
   - **When several PRs are open,** trial-merge them to find an order without
     conflicts.
   - Move the ticket to **Testing**.
7. **Watch the PR until it is merged.**
   - **CI red:** find the root cause and fix it. One re-run at most. Never skip,
     disable or quarantine a test.
   - **Review comments:** do the small asks; take design asks to Tawanda as a
     proposal.
   - **Merge:** squash only, and automatically: as soon as every check on the
     PR's head is green, merge it, with no need to wait for Tawanda's go (owner
     rule, 2026-12-02, every repo).
8. **After the merge.**
   - **Check every run on the merge commit:**
     `gh api "repos/MpofuSlim/internet-banking/actions/runs?head_sha=<merge sha>"`.
   - **Green:** deploy to STAGING yourself at once, with no need for Tawanda
     (owner rule, 2026-12-02: "run it on staging from now on...no need for my
     intervention"), then tell Tawanda what was deployed, the rollback and the
     checks. Give Tawanda the production steps to run. Move a Task or Story to Done. A Bug
     waits for Tawanda's staging test.
   - **Red:** fix forward in a new PR.
     - A red image scan on a new OS CVE is fixed by raising that package's
       minimum version in the Dockerfile, with the CVE named in the comment above
       it.
     - A library CVE is fixed by the pom override.
9. **Frontend guides.** Any merged change that alters what a client calls gets
   one Markdown guide per client app:
   - name the app at the top;
   - one file per app; several tickets for the same app may share one;
   - mark every request field Required, Optional or Conditional (give the
     condition), and give its default;
   - use the real hosts, never a placeholder;
   - **deliver the guides to the frontend lead, Sedrick Nyanyiwa, in his Slack
     DM**: upload the files with a short note signed as Tawanda, then give
     Tawanda the message link.

   A change with no client surface needs no guide; say so. A Markdown file
   Tawanda asks for directly (a process doc, a summary) is sent as asked.
10. **Deploy:** this repo's own release procedure, with `CHANGELOG.md` updated in its house style; note what is running before you deploy, so the rollback is known.
    - **Staging: Claude runs it** (owner rule, 2026-12-02), with the functional
      checks the PR lists, on `innbucks-ticketing-staging` (`~/internet-banking`,
      Compose project `internet-banking`; it moved there from `innbucks-cbs-staging`
      on 2026-12-02, and nothing of it is left on cbs-staging). Work through the
      Remote Control folder on Tawanda's Mac. From a clean checkout of `main`, run
      `sh deploy/staging/deploy.sh`: it builds, uploads, and runs `box.sh up`, which
      builds with plain `docker build` (Compose cannot build on that box) and
      starts the stack. Then run `python3 check.py` on the box.
      `deploy/staging/README.md` has the rest. Leave the other stacks on that box
      (ticketing's k3s and its nginx sites) alone.
      Nothing else on the box changes without Tawanda's yes, and no secret is
      ever printed.
    - **Production: Tawanda runs it**, from the commands Claude hands over, at a
      quiet time, never during a live event or a big on-sale.
    - New features stay switched off in production until staging has proved
      them.

## CI: two sets of workflows, one per owner (2026-12-01)

**This repo is built by different workflows depending on whose copy it is.**
The new workflows' jobs carry `github.repository_owner != 'innbucks'`, so they
never run beside the organisation's own CI.

- **`ci.yml` is the innbucks organisation's CI, kept byte-for-byte as they wrote
  it, and is DISABLED in MpofuSlim's copy** (Actions → CI → Disable workflow; a
  repository setting, not a file change). It calls the organisation's shared
  workflows (`innbucks/ci-workflows`: build + test, then the release
  back-merge), which a repository outside that organisation cannot read, so here
  every run failed at startup with no jobs and `main` read red whatever the code
  did. **An `if:` on its jobs does not help**: GitHub resolves a reusable
  workflow before it evaluates any condition (tried on #2, still a startup
  failure). Don't edit the file to fix that here; it would no longer match the
  organisation's.
- **`test.yml` and `qodana_code_quality.yml` run everywhere else.** They follow
  the other repos' CI (ticketing-system, InnRewards, market-place,
  innbucks-loans):
  - `test.yml`: `./mvnw -B -ntp verify` on Java 17 (the tests and the JaCoCo
    floors), a coverage summary on the run page, the JaCoCo report as an
    artifact, and the PR-time `dependency-review`, which skips itself while the
    repo is private (it needs paid GitHub Advanced Security there).
  - `qodana_code_quality.yml` + `qodana.yaml`: static analysis on every PR and
    on `main`.
- **The build needs `innbucks.co.zw:core` from the innbucks organisation's
  GitHub Packages** (pom repository `github-innbucks`). This repo's own token
  cannot read another organisation's packages, so both workflows need two
  repository secrets: `INNBUCKS_PACKAGES_USER` and `INNBUCKS_PACKAGES_TOKEN`, a
  token with `read:packages` from an account in the innbucks organisation. Without
  them both jobs stop at their first step with an error that says so. Qodana also
  reads `QODANA_TOKEN`.
- **Every action is pinned to a commit SHA** with its version in a comment, and
  every workflow declares least-privilege `permissions:`. Bump the SHA and the
  comment together.
- **The Qodana linter must match the CLI the pinned action bundles**
  (`qodana-action` v2026.2.2 → linter `2026.2`). A mismatch is only a warning in
  the log, and the scan then fails to import the project and reports findings on
  code nobody touched. Move the linter in the same PR as any action bump. Before
  fixing a Qodana finding, check the log for `Roots ... were not resolved` and
  `Sanity summary`: either one means the findings are not real.
- **No image build here.** This service has no Dockerfile and does not run on
  the k3s cell, so there is no Release workflow. Releases follow this repo's own
  procedure (step 10 above).

<file_map>
## FILE MAP

### Templates
- `src/main/resources/templates/` - Thymeleaf templates by role (client/, admin/, backoffice/).
  `client/` and `admin/` are **FLAT** — `client/transfer.html`, `admin/departments.html`, … do not
  add a per-feature subfolder there. `backoffice/` **IS** subfoldered by feature: `client/`,
  `retail/`, `transactions/`, `telegraphic-transfer/`, `zimra/`, `stp/` (RTGS holiday calendar and
  the rest of the STP V2 suite), `onboarding/` (the client dual-control checker queue).
  `static/js/controllers/backoffice/` mirrors those subfolders.

### Feature Subsystems
Beyond core transactions/batches, these live under the same layered structure (entity in `domain/model`, logic in `service/impl`, endpoints in `controller/{api,view}/{role}`):
- **Tiered approval** - `ApprovalTier`, `ApprovalTierLimit`, `ApprovalTierAuditLog`; `ApprovalTierService` derives the required tier from an action amount (drives `AuthType.TIERED`).
- **Service-request batches** - `ServiceRequestBatch` + `ServiceRequestBatchService`; one CSV upload → one approval → consolidated email/PDF. Child `ServiceRequest`s carry `batchId`; standalone list filters `batchId IS NULL`. Uses `Action.SERVICE_REQUEST_BATCH`.
- **Invoice discounting (SAF)** - `Invoice` + `InvoiceDiscountingServiceImpl` (+ `OverdraftFacilityService` for the BankersRealm disbursement chain); granular `INVOICE_DISCOUNTING_*` permissions. Its own `idc_` tables: `idc_invoices` (columns grouped `bo_` / `quote_` / `disb_` via `@Column(name)`, Java names unchanged — an `@Index columnList` MUST name the column, `IdcTableNamingTest` pins it), `idc_debtor_suppliers`, and `idc_facilities` = `InvoiceDiscountingFacility`, which holds EVERY per-client setting (flags, limits, expiry, rates, bank ids) — **no row ≡ all off**, read through `InvoiceDiscountingFacilityService`, never `Participant`. ⚠️ The back office still edits it as `ParticipantDto` fields: `ParticipantMapper.mapFromDomain`/`mapFromDomainList` fill them from the facility (lists in ONE read) — a DTO built any other way renders the config page blank, and saving that page switches the supplier OFF. A refusal carries `rejectedByParty` (`SUPPLIER`/`DEBTOR`); the debtor's decline is no longer a `"Debtor: "` text prefix, the templates add the label. The disbursement resume stage is the `DisbursementStage` enum. ⚠️ **`_LIMITS_MANAGE` is NOT `_PROCESS`** — sizing a
  client's facility (`/api/back-office/client/*/invoice-discounting`, PUT-only) is deliberately
  separated from reviewing the invoices drawn against it (`_PROCESS`, on Credit Officer), because one
  permission covering both meant the two jobs could not be held by different people. ⚠️ **NO seeded
  role carries `_LIMITS_MANAGE`** — by request, pending the credit team naming who sizes facilities; it
  is granted per person from Admin → Roles and sits in `SeededRoleTest.DELIBERATELY_ADMIN_ONLY`
  alongside `AUDIT_EXPORT`, so **until it is granted only `ROLE_ADMIN` can set a limit**. Neither
  Credit role carries it; that IS the split, and `SecurityConfigCoverageTest` pins the matcher as whole rule text so a "tidy" back to
  `_PROCESS` cannot pass. **Reject answers to `_PROCESS` OR `_APPROVE`** (mirroring TT): dual control
  exists to stop one person paying money OUT, not to stop one person refusing. Every BO action button
  carries the authority its own POST needs — hiding is never the control, but a button that answers
  with bare Access denied is a defect. **PRICING IS PER SUPPLIER, NEVER GLOBAL** —
  `InvoiceDiscountingFacility.discountRate` / `feeRate`, set by credit beside the limit and
  REQUIRED once a corporate is supplier-enabled (guard mirrors the mandatory-expiry one). The old
  `INVOICE_DISCOUNTING_DEFAULT_*_RATE` settings are DELETED with no fallback: a global default would
  silently re-price every supplier nobody had priced. ⚠️ Rates ride
  `updateInvoiceDiscountingConfig`'s hand-rolled `changes` list — a setter without a matching
  `changes.add` makes a rate-only save fail "No changes detected" AND drops the audit record. Rates
  are deliberately NOT in that method's BR-resync trigger (BR is sent no rate yet — open question);
  `rateOnlyChangeDoesNotResyncBr` pins that so the day it changes is a deliberate one. `initiate`
  SNAPSHOTS rate/feeRate/tenor/discount/fee/net onto the invoice (`snapshotPricing`, mirroring
  `invoice-form.js`) — all six columns existed from build one and NOTHING wrote them, so no customer
  ever saw a price. ⚠️ The snapshot figures are **INDICATIVE**: the actual payout is the bank's
  sanctioned NET, recorded from the v3 read-back (`disbursedAmount` = NetDisbursementAmount, charge =
  ChargeAmount) — so an estimate is only ever labelled as one, and only the read-back figures are shown as
  what was transferred. Two approval legs: the **client's** approvers (`Action.INVOICE_DISCOUNTING`, via `ApprovalDelegator` like every other approvable resource) and then the **bank's own** review in back office (review → approve/reject, with hold/release; dual control — the reviewer may not also approve). Disbursement is job-driven and retried up to `invoiceDisbursementMaxAttempts`, on a `fixedDelay` (`app.job.schedule.invoice-disbursement-delay`, ~5 min) that only PAYS inside the **payout window: weekdays 08:00–17:00, never on an RTGS holiday** (`app.job.invoice-disbursement.window-start`/`-end`; business answer Q5, 2026-09-16) — the window is a guard in `InvoiceDisbursementProcessor.withinPayoutWindow`, NOT a cron, because a cron cannot honour the holiday calendar; a tick outside it returns without claiming, so a 17:05 approval pays next business morning. The holiday read is `BusinessDayGate` — fail-open, so trustlink being down (e.g. locally) logs a stack trace and pays anyway. ⚠️ The old cron key `app.job.schedule.invoice-disbursement` is DEAD (nothing reads it — a leftover is inert) and should be removed from config server; the hazard is copying its cron value onto the NEW `-delay` key, because a cron STRING on a `fixedDelayString` key stops the app booting. The attempt cap is unchanged, so five attempts five minutes apart burn in ~25 minutes inside the window — which makes `invoiceReviewNotificationRecipients` a per-env deploy requirement, not a nicety. ⚠️ **`ERROR` is RECOVERABLE, not terminal-with-no-recovery**: back office retries it from the invoice page (`retryDisbursement`, single `INVOICE_DISCOUNTING_PROCESS` permission — the invoice was already dual-controlled twice, so a re-drive of the SAME authorised payment is not maker-checker). ⚠️ `retryDisbursement` REFUSES an `ERROR` invoice with no `boApprovedBy` — `initiate()` parks a submission the client's approval engine refused in the SAME status (a TIERED supplier whose tiers miss the amount), and nobody approved that one; the template hides the Retry card on the same predicate. Two failure shapes, told apart by the real column `disbursementOutcomeUnknown` and NEVER by `responseDescription` text: a spent attempt cap (BR said no — safe, needs only a reason) vs a park (BR gave no answer, may already have paid — the retry additionally REQUIRES `verifiedAtBank`, the officer's attestation; that flag is the only thing between a retry and a double payment). ⚠️ The retry MUST write a non-blank `responseDescription` — `processDisbursement` reads `SUBMITTED` + blank as an attempt that died mid-call and instantly re-parks it. Terminal failures email `invoiceReviewNotificationRecipients` and surface in THREE places, all driven by the one `countByStatus(ERROR)` predicate so they can never tell different stories: an attention chip in the invoices page header (the dashboard's own `.dash-attention-chip`, shown only when non-zero, and a one-click filter to what it counts), a **back-office dashboard card + danger pulse chip** (gated on `INVOICE_DISCOUNTING_VIEW`), and the list's status **select** — the STP filter-bar idiom (search + status + date window + Filter/Clear), NOT tabs. Bank-side steps append to the invoice's `BackOfficeReview` row (`ReviewResourceType.INVOICE_DISCOUNTING`) via `recordEvent` — append-only, INTERNAL, wrapped-and-swallowed; for an invoice the review row is a TIMELINE CONTAINER whose own `status` is not authoritative (driving the review state machine would double the maker-checker check and refuse invoices reviewed before it existed). ⚠️ `recordEvent` is a no-op without a review row, and rows open at client final approval — so the container is opened LAZILY on first append too, or every invoice that predates the timeline (i.e. every one already stuck in `ERROR`) records nothing for the rest of its life. Set-up changes (supplier/anchor enabled or disabled, limit/expiry/rates, approved-supplier add/remove) email the company's approvers (+ an anchor's `CONFIRM_INVOICE` holders) and the bank's `INVOICE_FACILITY_NOTIFICATION` list via `InvoiceFacilityNotifier` — the read-back that checks a single-person screen. It compares `FacilityTerms` before/after (bank identifiers deliberately excluded), resolves recipients in the tx but SENDS after commit, skips the client while its `ClientFeature.INVOICE_DISCOUNTING` is off, and uses repositories because the services would close a constructor cycle. A new client-visible facility field MUST join `FacilityTerms` or its changes are never announced. CSV export is a separate supervisor permission `INVOICE_DISCOUNTING_EXPORT` (hand-run grant per env), date-window REQUIRED and capped by `INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS`. ⚠️ The list and the export share ONE null-tolerant query (`searchBackOffice`), and every nullable parameter in it carries a `CAST` — PostgreSQL cannot type a null bind, so without them the screen 500s on its default load (`lower(bytea)`, then `could not determine data type of parameter $8`). H2 tolerates the untyped nulls, so **no unit test can catch a cast being removed**. Gated by `ClientFeature.INVOICE_DISCOUNTING` (per client TYPE, ships dark) **layered above** the per-client supplier enablement the credit team manages — the matrix gate covers SUBMISSION only (view pages + `initiate`); approvals and disbursement of in-flight invoices deliberately keep flowing when it is switched off. ⚠️ `initiate` MUST use the **amount-aware** `initiateAction(action, amount, currency)` — an invoice carries a value, so the no-amount overload leaves a `TIERED` participant unable to resolve a tier and **every invoice is refused on submit**.
- **Client dual control (BO onboarding + maintenance)** - `BackOfficeChangeRequest` + `BackOfficeChangeRequestServiceImpl`; a maker captures, a checker decides, and the real entity is materialized **only in the approval callback** — which is what keeps `UserService.post`'s credentials email from firing at capture. Modelled on the STP maker-checker subsystem, on the SAME `QueuedAction`/`ApprovalDelegator` engine, with its OWN status enum (`BackOfficeChangeRequestStatus`, mirroring `StpMessageActionStatus` — `PENDING_AUTHORIZATION` is the only approval-eligible state and `COMPLETED`/`FAILED` mean POST-approval execution, which `TranStatus` cannot say), two new Actions (`CLIENT_ONBOARDING`, `CLIENT_MAINTENANCE`) and two permission pairs `ONBOARDING_INITIATE`/`_APPROVE` + `CLIENT_MAINTAIN_INITIATE`/`_APPROVE` (makers seed on System Support, checkers on System Support Supervisor), plus a read-only `ONBOARDING_VIEW` that opens the queue without either half. The row holds a JSON `payload` (never a half-built entity) plus a `beforeSnapshot`; `BackOfficeOperation` is the discriminator selecting a `BackOfficeChangeHandler` bean, so **a future dual-controlled BO op is one enum value + one handler** — each handler calls the EXISTING service the screen used to call directly, so no rule or audit record is duplicated. ⚠️ **EIGHT engine sites, and three of them are easy to miss** (`Action.BANK_TAX_PAYMENT` is the latest action wired through all of them; `AuthorizationServiceImplTest.BankTax` shows what each miss looks like)**:** `hasBackOfficeInitiatePermission`, `hasBackOfficeApprovePermission`, `isAmountLessAction`, `isBackOfficeApprovedAction`, `TokenServiceImpl`'s OTP arm, **`authorizeAction`'s own action switch (whose `default` arm is FORBIDDEN — miss it and every approval is refused while the engine looks correct)**, **`initiateActionInternal`'s hardcoded action list, which GATES whether the initiator permission check (client INITIATE or `hasBackOfficeInitiatePermission`) runs at all** — miss that and the maker permission is never checked by the engine, leaving the URL matchers as the only gate — and **`isClientApprover`, which `initiateActionApproval` runs BEFORE minting the OTP**: an action decided by anyone other than an APPROVE holder (the debtor's `CONFIRM_INVOICE`, the self-service `ZIMRA_REGISTRATION` initiator) dies at "request code" without a case there. ⚠️ QueuedAction `clientId` = `WebUtil.getParticipantId()` (the BO participant), NEVER the target client, or the engine derives the CLIENT's authType and routes a bank approval through the client's own approvers; do NOT set `authType` (the engine overwrites it). Kill switch `serviceConfig.onboardingMakerCheckerEnabled` (**default FALSE — ships dark**; ops sets it true per env in config server once checkers are staffed; needs a restart, no `@RefreshScope`) — deliberately a `ServiceConfig` flag, NOT a `ClientFeature` (the matrix is for client-facing capabilities). ⚠️ The flag gates BEHAVIOUR only — the rerouted permission matchers apply regardless, so the role-grant SQL runs at every deploy, on or off. ⚠️ **OFF still demands the operation's ORIGINAL permission** (`BackOfficeOperation.legacyPermission(targetType)`, checked in `submit()` before `applyDirectly`, type-aware so an individual's record answers to `INDIVIDUALS_MANAGE`): the grant script hands the capture authority to every role holding ANY of the six old manage permissions, and with no checker that authority alone let a System Support officer rewrite a client's approval tiers single-handed — a thing 1.2.8 refused. Off must mean exactly what the previous build did, so never drop the old `*_MANAGE` grants and never make a new operation's legacy permission the capture authority itself. `submit()` also refuses a `BACK_OFFICE` target outright (a "corporate user" captured against the bank's participant is a back-office login carrying whatever roles the payload names). ⚠️ **The flag is checked in `submit()`, not in the controllers or the JS**: with it off the handler runs inline and the endpoint answers `"00"` instead of `"003"`, so the browser never needs to know the mode — JS branches on the response via helper.js `displayChangeOutcome`. ⚠️ `processApproval` is `@Transactional(NOT_SUPPORTED)` like STP's: a handler failing on a DB constraint marks its own tx rollback-only, and under shared propagation that verdict takes the catch block's `FAILED` write with it — checker 500s, row sticks pending, record blocked for good. ⚠️ `submit` catches a THROW from `initiateAction` (the pending-request cap throws, and a checked exception does not roll back) and closes the row, or an orphan `PENDING_AUTHORIZATION` commits with no `QueuedAction`. Snapshot conflict → `FAILED` ("changed by someone else"), never a silent overwrite; snapshots MUST use `LinkedHashMap` (the compare is a raw JSON string equals and `Map.of` salts key order per JVM — an unchanged record would fail across a restart or between nodes). One-in-flight is keyed **(targetId, operation)** — repository pre-check PLUS a partial unique index (`docs/db/back-office-change-request-pending-unique.sql`); unqualified it would let a pending details edit block an urgent deactivation of the same client. Creates carry a null `targetId` and are deliberately unconstrained, so they get capture-time duplicate `validate()` instead — against EXISTING users AND against the pending creates (`PendingUsernameGuard`, both create operations, case-insensitive like `isUsernameTaken`): checking only existing users left a gap the width of the queue, and a checker approved a second capture of the same username in good faith only for it to die as "Approved but not applied" (found live 2026-09-06). **EXCLUDED on purpose:** corporate shell creation (inert), password reset (client-initiated), invoice-discounting facility config (own admin-only permission model), per-client feature overrides (the ops kill switch). Rerouted matchers **replace** the old `CORPORATE_*_MANAGE`/`PROFILE_ACCESS_MANAGE`/`INDIVIDUALS_MANAGE` grants on those mutations — `docs/db/client-dual-control-role-grants.sql` MUST run in the deploy window or the screens go dark. ⚠️ **`serviceConfig.maxUserPendingActions` defaults to 5** and counts a maker's OPEN actions — onboarding a real client is six-plus captures, so a maker hits "maximum pending actions" mid-onboarding; raise it per env deliberately rather than discovering it live. Checker queue at `/back-office/onboarding/approvals`, request page at `/approvals/{id}` (the address the approver emails deep-link to). ⚠️ **Model the ENGINE wiring on STP, but the ROW on Transaction's initiator/approver pair** — `initiatorName` snapshot at capture, `approvedBy`/`rejectedBy` `List<String>` prepended via `WebUtil.prependCurrentUser` in the hooks, `rejectedReason` separate from `failureMessage` (post-approval execution ONLY), `processed` set on approve, reject AND cancel. STP skipped the pair and this subsystem inherited the gap until QA (2026-09-04); `docs/plans/standardise-stp-request-row.md` closes it on STP. Never add a `decidedBy` scalar or read `QueuedActionEvent` for display. ⚠️ A handler's checked `ValidationException` crosses the Spring proxy wrapped in `UndeclaredThrowableException` (message null) — `explain()` walks the cause chain; a bare `instanceof` at the catch records EVERY validation failure as the generic sentence. Failure surfaces: `countFailed()` is UNSCOPED (nobody's queue any more) and windowed to the last 2 days keyed on `processed` (FAILED is terminal, nothing clears it) — every surface states the window; per-client outstanding read `requests/for-client/{id}` feeds the client-header badges and is windowed the same way. A failure emails the maker AND every approve-permission holder. **Failure surfaces** (mirroring the invoice-discounting idiom): the queue header carries a red `.dash-attention-chip` that one-click-filters to `FAILED`, the back-office dashboard has a **Client approvals** card (headline = the queue, footnote = failures in danger tone, gated on the same six authorities as the queue page) plus TWO pulse chips — warning for the queue depth, **danger for the not-applied count**, deep-linking to `approvals?status=FAILED` (the card's own stretched-link opens the default queue, and its headline number is the QUEUE, not the failures — without the danger chip a dashboard whose only outstanding item is a failed change reads "All queues clear"), and every client page shows two compact badges in its header line (`fragments/client-change-banner.html`, beside "linked users") naming what is waiting or was not applied. ⚠️ **BOTH failure surfaces are WINDOWED to `FAILED_LOOKBACK_DAYS` (2) and keyed on `processed`, never `created`** — `FAILED` is terminal and re-capturing writes a NEW row, so an all-time figure only ever climbs until nobody reads it; keyed on capture time a request approved this morning would be born outside the window. The count (`countByStatusAndProcessedAfter`) and the per-client list (`findOutstandingForClient(clientId, failedSince)`) take the SAME cutoff from one `failedSince()` helper — the client list was UNwindowed until 2026-09-05 and left a failure on a client's header for ever while the chip had long stopped counting it. Only the FAILED half is windowed: a `PENDING_AUTHORIZATION` row is live work at any age. **Every surface showing the number must SAY the window** (chip, dashboard footnote, dashboard danger chip, client badge), and the trade is that a failure nobody handled inside it stops being announced (an explicit acknowledge is the alternative, not built). ⚠️ **A "later capture supersedes the failure" rule was considered and REJECTED**: with the kill switch OFF `submit` applies inline and writes NO row, so nothing would ever supersede a failure recorded before the switch was thrown. One state, one name everywhere — `statusBadge`'s label map uses the STATUS FILTER's words (`FAILED` → "Approved but not applied"), never the enum, and the long badge is allowed to wrap below `lg` or it drives the queue table into its own sideways scroll. ⚠️ The failure REASON reaches the officer only because `explain()` walks the cause chain: handlers reach the client services through Spring proxies, so a `ValidationException` arrives wrapped in an `UndeclaredThrowableException` whose message is null — a bare `instanceof` recorded EVERY validation failure as the generic sentence and logged "could not be applied: null". The queue's `paginated` read takes an optional `clientId` so a badge that counts three opens exactly those three; a narrowed queue MUST show its clearable chip, or it silently omits other clients' work while reading as the whole queue.
- **Back-office departments** - `AdminDepartmentApiController` + `Group`/`GroupService`; scopes approval + list visibility by team when `systemSettingService.isDepartmentSegregationEnabled()` (the `DEPARTMENT_SEGREGATION_ENABLED` System Setting, falling back to `serviceConfig.departmentSegregationEnabled`; it is the emergency cross-department switch, so it must not need a restart).
- **Standing orders** - recurring payments; `StandingOrder` + `StandingOrderStatus` (its OWN enum), emitted per occurrence as a normal `INITIATED` transaction. ⚠️ Despite its name, **`TranStatus.SCHEDULED` is NOT used by standing orders** — it has zero references in `src/main`. Limits are `serviceConfig.standingOrder*` (max retries 2, auto-pause after 3 consecutive failures, execution-day cap 28), not hardcoded constants — except the two MANDATE caps (max months / max occurrences), which read `SystemSettingService` (`STANDING_ORDER_MAX_MONTHS` / `_MAX_OCCURRENCES`, config value as fallback) because a regulator changing mandate length must not wait for a restart. ⚠️ `StandingOrderDto` carries NO `@Max` on `totalOccurrences` and the form reads `maxOccurrences`/`maxMonths` from the model — a bean-validation or template constant would silently cap whatever ops configure.
- **File exports** - `FileExportService` for PDF/CSV report downloads.
- **Multi-profile access** - `UserProfileAccess` + `UserProfileAccessService` + `ProfileSwitchService`; one login reaching several companies (topbar profile switcher + My Profiles). The home company stays on `users.participant_id`; extra companies are links carrying their **own client `Permission` set** (`Role` is back-office-only — never put roles on a link). A switch re-issues the `AuthenticatedUser` principal for the target company, so all downstream scoping/approval/mandate code is unchanged. Gated by `ClientFeature.MULTI_PROFILE_ACCESS` (per client TYPE, resolved on the user's **HOME** company — back-office and client gates alike), migrated off the old `MULTI_PROFILE_ACCESS_ENABLED` system flag. ⚠️ **Any read that answers "who can act at this participant" MUST union active profile access** (`UserRepository.findProfileMembers` / `searchProfileMembers` / `countProfileMembers` / `findProfileMember`, plus the two participant+permission approver queries). Miss the approver queries and linked approvers are never told there is anything to approve; miss the user LIST and they cannot be added to an approval tier, so at a `TIERED` client they are **notified and then refused**. A read that answers "whose record names this participant" (e.g. duplicate detection) must NOT union — `findAllByParticipantId` stays native-only. ⚠️ **Revocation must bite a LIVE session:** `SessionValidityInterceptor` re-validates EVERY authenticated request against the database (one indexed read; permissions/roles are EAGER so the mandate is free). A deactivated or deleted user's session **ends**; a changed mandate **re-issues the principal** so a revoked permission bites on the next request, not at next sign-in; withdrawn profile access **returns the session to the user's own profile**. Session auth builds the principal once at login and never looks again — without this, every revocation is a promise that only comes true when the person happens to log out. See [docs/flows/multi-profile-access-flow.md](docs/flows/multi-profile-access-flow.md).
- **Audit trail** - `AuditLog` (append-only, monthly-partitioned) + the `audit/` package. Publish through `AuditEventPublisher`; NEVER touch the entity or repository directly. Approvals are audited CENTRALLY in `ApprovalDelegator` — do not publish approve/reject from a service. Back office reads it at `/admin/audit`, gated on `AUDIT_VIEW` (export needs `AUDIT_EXPORT`). **What becomes of money a FAILED payment had already taken** (a two-leg transfer's first leg, a batch entry's share) is recorded against the PAYMENT by `audit/RefundAudit`: `TRANSACTION_REFUND_QUEUED` / `_NOT_AUTOMATIC` / `_COMPLETED` / `_FAILED`. `SafTransactionServiceImpl.post` publishes `_QUEUED` for every reversal row written `PENDING` (so queueing a refund cannot skip it; a row that could NOT be written is `_QUEUED` with result FAILURE — `refundCouldNotBeQueued` — never `_NOT_AUTOMATIC`, because the failed-transfers job may queue it seconds later), `refundIsNotAutomatic` publishes where nothing gives the money back (beside the ERROR line that says so, where there is one), and `processPendingReversals` publishes how a row ended — after its own save, and even if that save fails. ⚠️ A reason says "owed" ONLY where the second leg is KNOWN not to have happened: a LISTED answer, back office's own verdict, or a leg never sent while `NeverLeftProof` holds. Otherwise it says what to check (`bankRefundIsBackOffices`, `walletRefundAfterARefusal`, `bulkPayoutRefundIsBackOffices`; a reversal row `COMPLETED` on a final code is `_FAILED` and "check" — "already reversed" is such a code). The hand settle's detail and the screen follow the same rule (`refundQueued` / `owedManualRefund` / `refundToCheckFirst`). ⚠️ A FAILURE is kept at once whatever becomes of the transaction around it, so a row a settle writes off at birth is recorded by the settle AFTER its transaction (`settleHeldBankToWallet`), never by `post`. ⚠️ `post` is `@Transactional(SUPPORTS)` on purpose: the class is `@Transactional`, a class-level attribute applies only to methods the class DECLARES, and an override left alone would open a transaction around the row and its record. ⚠️ No detail name may contain a fragment `AuditSanitizer` masks. Batch entries of a pool-funded batch that the bank or the wallet refuses, or the dispatcher turns away, are recorded whatever `bulkEntryRefundEnabled` says; NOT recorded: an entry that ended in `ERROR`, RTGS/ZIPIT batches, and the "settled elsewhere meanwhile" alarms. See [docs/guides/audit-trail.md](docs/guides/audit-trail.md).
- **Telegraphic transfer (SWIFT)** - `ExtendedType.TELEGRAPHIC` + `BackOfficeTelegraphicTransferService`; an international wire raised by the client, then processed BY HAND by International Banking — so it rests at `ResponseCodes.TRAN_PENDING_BACK_OFFICE_PROCESSING` ("003" = approved, awaiting back office), NOT "pending authorization". Carries exchange-control metadata off the paper form: `PaymentBasis` (`ADVANCE_PAYMENT` also needs a `PaymentType` `FULL`/`PART`; `CREDIT_TERMS` needs a Bill of Entry and no payment type), beneficiary building name, and a per-document `TelegraphicTransferDocumentType`. ⚠️ Document type is deliberately NOT `AttachmentCategory`: category keys the upload policy AND the back-office authorization gate (an `INVOICE` category resolves to `INVOICE_DISCOUNTING_VIEW`, which an IB officer does not hold), so the category stays `TELEGRAPHIC_TRANSFER_SUPPORTING`. Gated by `ClientFeature.TELEGRAPHIC_TRANSFER` (per client TYPE; ships **OFF/OFF**, its intended live state is corporate-only which ops sets on the Client Features screen), migrated off the old `TELEGRAPHIC_TRANSFER_ENABLED` system flag.
- **Client feature matrix** - `ClientFeature` + `ClientFeatureService` + admin **Client Features** screen (`/admin/client-features`), plus per-client exceptions on a client's Details tab. **THE canonical way to gate any client-facing feature, and the per-client-type KILL SWITCH** for a misbehaving one — per client TYPE (Corporate/Individual) with optional per-client overrides. Resolution: client override → type rule → OFF; reads live (no restart). Both halves of every gate read this one service: the nav hides what it says is off AND the service entry point refuses it (hiding is never security — every client user holds the same `ROLE_CLIENT` authorities). New client features hook in here, NEVER via a new `SystemSetting` flag. **Two seed conventions:** a genuinely NEW/dark-launched feature seeds **OFF** (ships dark, ops enables); a feature that is already LIVE and being brought under the matrix as a kill switch seeds **ON** (or it withdraws a live capability on deploy). Current features (17): batch payments, service requests, cash-request batches, USD cash requests (dark — a POLICY switch widening cash-request source eligibility from read-only custodial accounts to full-access USD/FCA BANK accounts, wallets excluded; OFF = custodial-only, which is also the revert), telegraphic transfers (dark), ZIPIT (dark), RTGS, internal transfers, own-account transfers, wallet transfers, standing orders, airtime, ZIMRA customs duty (dark), ZIMRA domestic tax (dark), beneficiaries, multi-profile access (dark), invoice discounting (dark — the TYPE-level kill switch layered above the per-client supplier enablement; gates SUBMISSION only, in-flight invoices keep flowing). ⚠️ **ZIMRA seeds dark on BOTH types, and the matrix is the ONLY gate** — a corporate registers its own TIN and tax accounts (self-service, behind `ZIMRA_DOMESTIC_TAX`; see the ZIMRA registration bullet), so switching the feature on IS go-live; ops enables ZIMRA (and narrows domestic tax to corporates) only after sign-off. `featureGate()` in `TransactionServiceImpl` maps EVERY transfer/payment `ExtendedType` to its feature — a PAYMENT splits airtime vs ZIMRA by **provider**, ZIMRA splits domestic-vs-customs by **product**, and wallet-resolved transfers answer to `WALLET_TRANSFER` (no own view page). ⚠️ **Beneficiaries has TWO entry points**: the standalone page (`create` — refused when off) and mid-transfer "save beneficiary" (`createFromTransaction` — **silently skipped** when off so the transfer is never aborted). ⚠️ Multi-profile resolves on the user's **HOME** company type, not the active profile (or a corporate who switches into an individual profile loses the switcher). A feature-off view guard redirects home with a `flashError` toast (the layout bridges `flashError`/`flashSuccess` → `displayToaster`; a bare `error` flash is dropped). New enum value needs NO deploy SQL (`EnumCheckConstraintReconciler`) and NO `@ColumnDefault` change (the entity already has one).
- **System settings** - `SystemSettingService` holds the lone surviving runtime system flag `AUDIT_ENABLED` (the audit-pipeline kill switch — a system-wide switch, not per client type) plus config blobs (RTGS thresholds, branch codes); read via `isFeatureEnabled(...)`, toggled from admin System Settings with **no restart**. It also holds the **runtime business rules** (beneficiary cap, statement window, pending-action cap, standing-order mandate caps, department segregation, the RTGS/TT notification toggles, approver-name visibility, the airtime catalogue, and every notification recipient list via `getRecipients(RecipientList)` — two rows per list, `<LIST>_RECIPIENTS` / `<LIST>_CC_RECIPIENTS`, comma-separated) — one typed getter per key, absent/disabled/blank row → the matching `serviceConfig` value, so a fresh environment behaves as config-server says. ⚠️ **Known keys are VALIDATED ON SAVE** (`ValueShape` in the impl): the screen is generic, and without it a typo is accepted, audited and only discovered as a read-time fallback the admin never sees. A new tunable MUST register its shape there. Refusals reach the screen through a CONTROLLER-SCOPED `@ExceptionHandler(IllegalArgumentException)` on `AdminSystemSettingApiController` (plain-text 400, same shape as core's ValidationException handler) — do NOT lift it into `GlobalControllerAdvice`, where every stray IAE would become a 400 carrying internals. Booleans are the literal text `true`/`false`; the row's *enabled* flag means "override active" (disabled → fallback), NOT the switch itself — only `AUDIT_ENABLED` predates that. Recipient rows are validated ADDRESS BY ADDRESS on save (plain `mailbox@domain.tld`, no display names) and a bad address that got in anyway is skipped at send time, never allowed to abort the email. What stays on config-server: security posture, money routing, boot-bound values — a setting is a single-person edit with no maker-checker. ⚠️ The client-facing feature flags (`ZIPIT_ENABLED`, `TELEGRAPHIC_TRANSFER_ENABLED`, `MULTI_PROFILE_ACCESS_ENABLED`) were **RETIRED onto the ClientFeature matrix** — a one-time boot migration (`ClientFeatureService.retireLegacyFeatureFlags`) deletes the old rows. Do NOT reintroduce a client feature as a system setting; a feature flag for a client-facing capability belongs on the matrix, and NEVER a `serviceConfig` value.
- **Document attachments** - `AttachmentService` + `AttachmentCategory`/`ScanStatus`; category is load-bearing twice (upload policy AND back-office authorization gate) — never reuse it as free-form metadata. See [docs/guides/document-attachments.md](docs/guides/document-attachments.md).
- **Back-office review** - `BackOfficeReviewService` + `ReviewEventType`/`ReviewResourceType`/`ReviewVisibility`; the hand-processing queue behind RTGS and telegraphic transfers.
- **Held wallet legs (unknown outcome)** - `util/WalletLegOutcome` + `WalletLegVerdict` + `HeldWalletState`; `TransactionService.settleHeldWalletLeg`. A `BANK_TO_WALLET`/`WALLET_TO_BANK` whose wallet leg answered "still being processed", or whose call timed out after the request may have left (`mayHaveLeft`), is **held**: `PROCESSING` + response code `009` — ONE predicate, `WalletLegOutcome.isHeld`, JPQL twin `TransactionRepository.HELD_WALLET_LINE`; never test it any other way. ⚠️ ONLY three-char `009`; two-char `09` and `096` are definitive answers, `002` an ordinary one. ⚠️ **Prerequisite:** veengu-integration must already answer `009` for "still being processed" and no longer use `009` for missing configuration (veengu 1.3.7+) — before that build its in-progress answer is `002` (not held) and a missing-configuration `009` WOULD be held; the consent enquiry the job reads is veengu 1.3.8+. Neither paid nor failed, so every "failed" reader skips it: the batch settle sweep (`settleAnsweredProcessingChildren`), the refund job (`getFailedTransactions`), the Failed Payments file (`statusNot PROCESSING` — it is in upload format, a re-upload pays twice) and a standing-order retry (the schedule advances; a retry is a NEW reference nothing de-duplicates). A held line **keeps its batch open** until settled. Enquiry job `reconcileHeldWalletTransactions` ships **OFF** (`serviceConfig.walletOutcomeEnquiryEnabled`), claims per row (`claimHeldWalletLineForEnquiry` stamps `updated`), caps at 45 attempts, NEVER enquires a line with no wallet consent id (a bulk batch shares one reference — nothing else picks out the line) nor a claimed bank credit, and a verdict counts only when its upstream reference IS the consent (`WalletLegVerdict.of`). ⚠️ Every settle is a guarded UPDATE that repeats `HELD_WALLET_LINE` in its WHERE — NEVER `put()` on a held line (a version-blind overlay of a stale snapshot over whatever the line became); a declined bank-to-wallet writes its debit reversal in the SAME transaction (bulk: `ABORTED`, refunded by hand). Wallet-to-bank is **claim-then-credit**: a confirmed wallet debit stamps credit code `009` (the claim), sends the bank credit ONCE, and an unanswered credit is NEVER re-sent — it stays held (`BANK_CREDIT_UNCONFIRMED`) for back office, whose decline means the wallet debit must be given back: automatically when `wallet-debit-reversal-enabled` is on, otherwise (and for a bulk line) the customer is owed a manual refund. A DISPATCH whose bank credit timed out after the wallet debit is stamped the same claim marks and held in that state; `WalletLegOutcome.BANK_CREDIT_IN_PROGRESS_DESCRIPTION` is what tells our mark from the bank answering `009` itself (an answer, never held). A declined bank credit stores the house failure wording — the refund lives in the reversal row when one is queued (`TransactionServiceImpl.refundsWalletDebit` is the ONE place that decides it: switched on, not bulk, and — when the bank itself answered — an answer listed in `reverse-wallet-debit-response-codes`; `TransactionProcessor.reverseWalletDebit` posts it to the WALLET platform) and otherwise in the ERROR log, the payment's own `TRANSACTION_REFUND_*` audit records and the hand settle's audit detail — `refundQueued` when the reversal was queued, `owedManualRefund` when the credit is KNOWN not to have happened (a listed bank answer, or back office's own verdict), `refundToCheckFirst` after any other refusal (`walletRefundAfterARefusal`: the bank may have credited the account, and "owed" is how it gets paid twice); no name may contain a fragment `AuditSanitizer` masks — never the customer-visible description. **Back-office queue** "Unconfirmed Payments" — held wallet lines AND held utility payments, one queue (`/back-office/transactions/wallet-outcomes`, `BackOfficeWalletOutcomeApiController`, no `@PreAuthorize` — the URL rule is the whole gate) lists every held payment (`TransactionRepository.HELD_PAYMENT`), row state from `HeldWalletState.of` (never re-derived in JS), and settles by hand via `settleHeldWalletLegByHand`: verdict PAID/DECLINED, reason ≤ 500 and the officer's attestation REQUIRED in the service (denied is audited before the throw), plus `expectedState` — the state the officer was shown; a payment that moved since is refused and audited denied, or a wallet-debit check would mark a bank credit paid. A payment an enquiry job is still checking (`checkingAutomatically`, mirroring the job's candidate query; the row's flag shows "Checking automatically" instead of Settle) is refused too: "not received" is true only for now. The screen reads the settled row's `responseCode` and warns when a PAID ended non-`000` (the bank declined the resumed credit); `WALLET_OUTCOME_SETTLED` records who and why, the reason NEVER reaches the customer-visible description. One permission `WALLET_OUTCOME_PROCESS` (Transfers domain — the verb/VIEW rules of `SystemPermissionTest`) reads AND settles, seeded on Operations Supervisor only; existing environments MUST run `docs/db/wallet-outcome-process-role-grant.sql`. Dashboard: danger pulse chip off `.../count`, gated by a hidden `#walletOutcomesGate` marker (no card). The approve endpoints return the transaction itself, so an in-flight transfer reaches the browser as `status: PROCESSING` — helper.js `isStillProcessingResponse` keys on that, never on the code. The daily recon extract carries `PROCESSING` rows (stamped `processed`) on the send day and again with the final code on the settle day. The receipt email (`sendTransactionConfirmation`) names the transaction's CLIENT and copies the acting user only when they belong to that client — on a hand settle the acting user is a bank officer. ⚠️ **Read timeouts on the two money rails (veengu-integration, bankers-realm-integration) are 90 s and MUST exceed the upstream's own worst case** — give up first and the upstream's answer, even "still processing", never arrives. Two legs make a dispatch up to 180 s, so `spring.lifecycle.timeout-per-shutdown-phase` should exceed it.
- **Held single-request transfers / an unanswered bank debit (unknown outcome)** - the bank-side twin of the two bullets around this one: `util/SingleLegOutcome`. An INTERNAL, OWN_ACCOUNT or RTGS transfer is ONE request (to bankers-realm, or to the wallet platform when paid from a wallet); when that request may have left (`mayHaveLeft`) while its answer was awaited (`awaitingAnswer` in `processApprovedTransaction` — never for a failure before the hand-over) it is **held** `PROCESSING` + `009` + `processed` stamped: `SingleLegOutcome.isHeld`, JPQL twin `TransactionRepository.HELD_SINGLE_LEG`. A `BANK_TO_WALLET` whose BANK DEBIT got no answer is held too, with OUR mark on the debit (debit code `009`, `WalletLegOutcome.BANK_DEBIT_IN_PROGRESS_DESCRIPTION`) and its wallet credit NOT sent. ⚠️ The bank ANSWERING `009` is an answer (`COMPLETED 009`), never a hold. **No enquiry job** — the bank is never asked and nothing is re-sent; only back office settles, on Unconfirmed Payments: states `BANK_TRANSFER_UNCONFIRMED` / `WALLET_TRANSFER_UNCONFIRMED` (PAID → `COMPLETED 000`, an RTGS's notice queued as on any success; DECLINED → `COMPLETED 006`, nothing moved) and `BANK_DEBIT_UNCONFIRMED` (DECLINED → `COMPLETED 006`, nothing moved; PAID → `claimHeldBankToWalletCredit`, then the wallet credit is sent ONCE and its answer ends the line as a dispatch's would — a refusal refunds the bank debit only when its code is in `reverse-debit-only-response-codes`; `009`, no code or no answer leave it held as `WALLET_CREDIT_UNCONFIRMED`). A wallet verdict never settles a line whose bank debit is the open question (`BANK_DEBIT_CONFIRMED` in the enquiry and settle queries). Kill switch `serviceConfig.unansweredTransferHoldEnabled` ships **ON**; off, new unanswered transfers fail at once as before and what is already held stays settleable. ⚠️ Held only when the request may have been CARRIED OUT (`SingleLegOutcome.mayHaveExecuted` = `mayHaveLeft` minus a connect timeout and the load balancer's own no-instance `503`): nothing clears a needless hold here but a person. **Two rules of every hand settle** (`settleHeldWalletLegByHand`, all states): a verdict is applied only while the line is still in the state the officer was shown (`settle(..., answeredFor)` — never let "not debited" be read as "not credited" for a second leg now in flight), and DECLINED is refused until `serviceConfig.heldDeclineGraceSeconds` (180, must exceed the Feign read timeout) after the line's `updated` stamp — a line is on the queue while its second leg is in the air. A BULK child or a standing-order occurrence settled DECLINED is recorded as owed (`owedManualRefund`) / not retried (`standingOrderId`).
- **Held utility payments (unknown outcome)** - the utility twin of the bullet above: `util/UtilityPaymentOutcome` + `UtilityPaymentVerdict`; `TransactionService.reconcileHeldUtilityPayment`. A `TranType.UTILITY` payment that utility-aggregator answered `009` (the provider has not confirmed, AFTER the customer was debited) or `096` (it does not know) — ONE rule, `UtilityPaymentOutcome.holdsOnDispatch` — or whose call may have left (`mayHaveLeft`), is **held**: `PROCESSING` + `009` (stored as `009` whatever was answered) — ONE predicate, `UtilityPaymentOutcome.isHeld`, JPQL twin `HELD_UTILITY_PAYMENT`; a call that provably never left stays `ERROR` `006`. ⚠️ On the `009` reply the aggregator's reference is the DEBIT's — it goes to `debitReference`; `upstreamReference` is shown as the provider's RECEIPT (detail page, `FileUtils` PDF) and only a `000` writes it. Enquiry job `reconcileHeldUtilityPayments` ships **ON** (`utilityOutcomeEnquiryEnabled`; ⚠️ the utility-aggregator build answering `025`/`009`, and `000` only for a payment the provider accepted, MUST be live first — a retired `004` reads "ask again", but an older aggregator answers `000` for a payment some billers refused, which this side cannot detect), schedule `app.job.schedule.utility-outcome-check`, grace `utilityOutcomeEnquiryGraceMinutes` 10 (keyed on `processed` — the aggregator may still be saving its row), interval `utilityOutcomeEnquiryIntervalMinutes` 5, cap `utilityOutcomeEnquiryMaxAttempts` 432 (≈ 36 h; ZIMRA resolves just after midnight); claim-then-process (`claimHeldUtilityPaymentForEnquiry` repeats all three conditions and stamps `updated`). **NEVER re-post the payment — only the ENQUIRY repeats.** ONE mapping, `UtilityPaymentVerdict.of`, OUTER code only: `000` → `COMPLETED 000` + receipt (never blanked) + audit + confirmation; `009`/the retired `004`/blank/null/throw → ask again; `025` (`ResponseCodes.TRAN_ORIGINAL_NOT_FOUND`) → `ERROR 025`, never recorded; `096` → the aggregator's stored unknown: `raiseHeldUtilityPaymentAttempts` leaves exactly ONE more enquiry (no new column — that IS "two identical answers, then stop"); any other code → `COMPLETED` with that code and the aggregator's description. Every outcome is ONE guarded `settleHeldUtilityPayment` UPDATE repeating `HELD_UTILITY_PAYMENT`, then reload → audit/email. Back office settles the rest on the same queue, state `UTILITY_PAYMENT_UNCONFIRMED`: PAID → `COMPLETED 000`, DECLINED → `COMPLETED 006`; the aggregator is never called, and not while the enquiry is still checking it (enabled and under its cap). Customer: `utility-payment.js` keys the in-progress message on `isStillProcessingResponse`, the detail pages (client and back office) show the do-not-pay-again sentence AS the **Response Description** row while the row is held — never a separate alert box. ⚠️ DISPLAY ONLY: `TransactionDto.held` is set by `TransactionMapper` from the two entity predicates (`WalletLegOutcome.isHeld || UtilityPaymentOutcome.isHeld`, so held wallet legs read the same way), the templates test `transaction.held` and never re-derive it from status/codes, and the stored `responseDescription` is untouched (a settle overwrites it; a settle reason never reaches it). The row stays present while held even when the stored description is blank. ONE sentence on both pages (user-worded: "Your payment is still being processed, so there is no need to pay again. Its status will be updated once it is complete. If you need help, contact the bank."), and helper.js `stillProcessingMessage(noun)` gives the same sentence to every immediate "still processing" result (`isStillProcessingResponse`), with "transfer" for a transfer.
- **STP messages (RTGS MT103 portal)** - back-office view of the MT103 traffic exchanged with TrustLink, at `/back-office/stp/messages` (templates + JS under `backoffice/stp/`). **The messages themselves live in trustlink-integration**, reached through `TrustlinkClient` — OB stores only `StpMessageActionRequest`, the local maker-checker row. THREE maker-checker verbs run on the STANDARD approval machinery (`Action.STP_MESSAGE_RESUBMIT` / `_REPAIR` / `_REPROCESS` → `QueuedAction` → `ApprovalDelegator`), so only an approved request reaches trustlink; `BackOfficeStpMessageActionServiceImpl` holds the reason, the display snapshots (repairs also carry `proposedChanges` JSON) and the upstream outcome, with one `ActionProfile` switch mapping verb → Action/permission/audit family. Resubmit = failed OUTBOUND re-sent; repair = FAILED/ERROR INBOUND with beneficiary corrections (whitelist: account/name/narration ONLY — trustlink is the authority); reprocess = same inbound retried UNCHANGED. Permission pairs are separate per verb (least privilege): all three INITIATEs seed with Operations Officer and all three APPROVEs with Operations Supervisor (repair's INITIATE moved from supervisor to officer by ops decision 2026-08-19 — the supervisor approval with comparison view + 2FA is the control; maker ≠ checker holds on every verb). ⚠️ **`BackOfficeStpMessageActionApiController` has NO `@PreAuthorize` — the `SecurityConfig` URL matchers ARE the entire gate**; `SecurityConfigCoverageTest` locks them, so never "tidy" a matcher without it. ⚠️ **A resubmit rotates the PAYMENT REFERENCE to `{base}R{n}`, never the UETR** (same payment = same UETR, and the channel's `upstreamReference` IS the UETR) — the network rejects a `:20:` it has already accepted; repair/reprocess rotate NOTHING. ⚠️ **trustlink-integration has NO `EnumCheckConstraintReconciler`**, so unlike this repo a new (or RENAMED) `SwiftMessageEventType` value needs one-time deploy SQL there — see its `docs/deploy/`.
- **ZIMRA registration (client self-service)** - `ZimraRegistrationRequest` (`zimra_registration_requests`, own `ZimraRegistrationStatus`) + `ZimraRegistrationServiceImpl`; a corporate nominates its own TIN and the accounts that may pay its domestic tax at `/payment/zimra/registration` (`ClientZimraController`, no class `@Secured` — non-initiators are REDIRECTED home, the API `ClientZimraApiController` answers 403). **Back office no longer registers a CLIENT** — it registers only the BANK itself, through this same service (see the Bank ZIMRA tax bullet) — (tab, `CORPORATE_ZIMRA_VIEW` and `/api/back-office/utility/register` are gone; the pre-deploy purge `docs/db/retire-corporate-zimra-view-permission.sql` MUST run before the build boots or holders of the old permission cannot sign in) — it reads the TIN on the corporate's Details tab and the nominated flag on Accounts. `Action.ZIMRA_REGISTRATION` is the first **self-service action** (`isSelfServiceAction`): the engine FORCES `AuthType.SIMPLE` before the TIERED block (2FA still follows the participant), `isClientApprover` is INITIATE-based for it, and BOTH `initiateActionApproval` and `authorizeAction` refuse anyone but the initiator — a colleague, an approver or a back-office officer who did not capture it (the bank's own registration is the one back-office capture, and its capturer confirms it). The SIGN_UP is sent from the CONFIRMATION (`processApproval`, `NOT_SUPPORTED`), never at capture; `000` moves participant TIN/name, every account flag and the row in ONE `transactionTemplate`; a decline (`004`/`006`) and an unknown outcome (throw/`096`, `outcomeUnknown`) both leave every record untouched but read differently on screen. Each save REPLACES the whole set (whether ZIMRA itself replaces or only adds is still open upstream, P0-2). A changed TIN is re-verified server-side at capture; the browser never supplies a taxpayer name. ⚠️ **Domestic tax is enforced on the payment path, capture AND dispatch** (`zimraDomesticTaxRefusal`: registered participant, nominated source account, registered TIN) — the aggregator never sees the client's source account, so this is the only per-account control; the dispatch refusal settles through the same `put` + `recordTransactionOutcome` as every failed dispatch. `canManageZimraRegistration` (advice, from the same participant load as `clientFeatures`) is the ONE rule the nav entry, the domestic-tax empty state and the page guard read. ⚠️ `ClientPaymentController` is `@Secured` at class level — a page that must redirect non-initiators cannot live there.
- **Bank ZIMRA tax (back office)** - finance register the BANK's own TIN + tax accounts and pay the bank's domestic tax from one back-office login, at the client's addresses — `/back-office/zimra/registration` and `/back-office/zimra/domestic`, API `/api/back-office/zimra/**` (`BackOfficeBankTaxController` + `BackOfficeBankTaxApiController`, templates/JS under `backoffice/zimra/tax-*`). ⚠️ The two pages share the FRONT COUNTER's prefix: `GET /back-office/zimra/**` answers to `ZIMRA_VIEW` (tellers), so their exact-path rules MUST stay ABOVE it in `SecurityConfig`, and the admin-only catch-all closes the API tree ONLY (a view pattern would shut tin-verification and customs) — `SecurityConfigCoverageTest.aFrontCounterZimraUserKeepsTheirPagesAndReachesNothingOfTheBanksTax` evaluates the rules in order and pins both. **There is no bank corporate:** the registrant is the `BACK_OFFICE` participant itself (its `tin`/`taxpayerName`, and `ClientAccount` rows on it flagged `zimraTaxAccount`). **Nothing is forked:** registration is `ZimraRegistrationServiceImpl` (the channel is the SESSION participant's type, never a body value) and a payment is an ordinary `Transaction` through `TransactionServiceImpl.initiate` → `ApprovalDelegator` → `zimraDomesticTaxRefusal` (capture AND dispatch) → the held-`009` path. Two permissions, **in NO seeded role** (`SeededRoleTest.DELIBERATELY_ADMIN_ONLY`; granted per person, never both to one): `ZIMRA_TAX_PAY_INITIATE` (register + capture + cancel) and `ZIMRA_TAX_PAY_APPROVE`. ⚠️ **NOT `ZIMRA_VIEW`/`ZIMRA_PROCESS` and NOT `TRANSFER_*`** — tellers hold those, and reuse would silently hand out money movement. That is why a bank tax payment is queued as its own **`Action.BANK_TAX_PAYMENT`**: the engine's back-office permission switch is keyed on `Action` alone. The value is chosen INSIDE `initiate` from the row that is actually queued (`isBankTaxPayment` = BACK_OFFICE owner + `featureGate` says `ZIMRA_DOMESTIC_TAX`; JPQL twin `TransactionRepository.BANK_TAX_PAYMENT`), so no endpoint can pick it. ⚠️ **Three gates, all load-bearing** — the generic `/api/back-office/transactions/*` endpoints are open to every transfer holder, so the URL rules on the bank's tax endpoints are NOT the control: (1) `initiate` refuses a bank tax capture without the permission and `cancelTransaction` likewise (it had no permission check at all before), (2) the engine maps the action to the pair at initiate, OTP request AND authorize, (3) the bank-tax controller loads every by-id row through `bankTaxPayment` (session participant + `isBankTaxPayment` + department), stamps type/provider/product on a capture and gates token resends on the action kind. `initiate` also REFUSES any other back-office-owned payment (airtime, customs, a domestic-tax body typed as a TRANSFER) — no screen, owner or account control exists for those. A bank tax payment's source is one of the participant's LINKED accounts BY ID (the client branch of `initiate`, entered on `ROLE_CLIENT || bankTax`), never the hand-typed back-office source. **Registration links the accounts** (user decision): finance enter account NUMBERS, the server inquires each one (`TransactionService.getAccountDetails`) at capture AND again at confirmation, stores only its own answer (`ZimraRegistrationRequest.capturedAccounts`, JSON of `ZimraCapturedAccountDto`; non-null ≡ back-office channel), and creates the `ClientAccount` rows ONLY on ZIMRA's `000`, inside the completing transaction. A dropped account is unflagged, never deleted. A capture carrying the other channel's field (`accountIds` from back office, `accounts` from a client) is refused. ⚠️ **Nothing proves an account is the bank's** — the registering officer sees the inquired holder name and confirms alone (accepted risk); the control is the second person on every payment. ⚠️ A local failure AFTER ZIMRA's `000` is recorded as outcome-UNKNOWN, never a decline. **GL accounts** are allowed: `AccountNumbers.isGeneralLedger` (6 characters, mirroring bankers-realm) + an optional branch chosen at registration, stored on the row's `branchId` and copied to `sourceAccountBranch` at capture (blank = head office; a body-supplied branch is always overwritten). ⚠️ Whether ZIMRA's SIGN_UP accepts a 6-digit GL number is an OPEN upstream question — a decline creates nothing. **ONE history, mirrored naming** (user rule: back office follows the client rails): the nav is a **Payments** menu (`bi-wallet2`, gated on `ZIMRA_TAX_PAY_INITIATE`) holding **ZIMRA Domestic Tax** and **ZIMRA Tax Accounts** — the client's names and page titles, never "Bank ZIMRA Tax" — and there is NO tax-payments list page: bank tax payments sit in the one back-office **Transaction History** (`/back-office/transactions`). **`BackOfficeTransactionKind` is THE way to add a back-office transaction type** (`TRANSFER`, `BANK_TAX`): each constant carries its `Action`, its view / initiate / approve permissions and the API base its detail buttons post to, with `mayView()` / `mayInitiate()` / `mayApprove()` (ROLE_ADMIN = all); `TransactionService.backOfficeKindOf` is the ONE resolver. **A new payment type = one constant + its predicate in the resolver + its flag on the history query — NEVER its own list page, detail URL or redirect.** Everything reads the map: the history (`searchBackOfficeTransactions`, ONE query, a boolean per kind taken from `mayView()` on the SESSION, never a request parameter — the OR is parenthesised or it escapes the participant/department filter) and the ONE detail page `/back-office/transactions/{id}` (`BackOfficeTransactionController`: session-participant row + department + `kind.mayView()`, and EVERY miss answers exactly like a missing row; `apiBase` / `canDecide` / `canCancel` come from the kind, so a button whose POST would be refused is not rendered). ⚠️ The URL rule for the history, `/back-office/transactions/*` and the paginated read is only the DOOR — it opens to the UNION of the kinds' view permissions (`SecurityConfigCoverageTest` pins that it names exactly that union, and that the rtgs / wallet-outcomes / telegraphic-transfer rules stay above the one-segment pattern); the per-row kind check is the gate. POSTs and the confirmation download stay per kind (`/api/back-office/transactions/*` vs `/api/back-office/zimra/payments/*`, each with its own load-guard). The approval engine stays the authority on decisions; `BackOfficeTransactionKindTest` pins that the kind's permissions equal the engine's own `backOfficeInitiatePermission` / `backOfficeApprovePermission` for its action. Both detail pages word the approval result through helper.js `transactionNoun()` (a payment is not "Your transfer"). No kill switch beyond the permissions (the feature matrix says yes to BACK_OFFICE by design). ⚠️ The back-office participant must NOT be `AuthType.SIMPLE` — read-only check `docs/db/bank-tax-readiness-check.sql`, which also finds a second participant holding the same TIN (the old bank corporate: switch its `ZIMRA_DOMESTIC_TAX` off right after the first back-office registration).
- **Individual banking** - `ParticipantType` (`CORPORATE, INDIVIDUAL, BACK_OFFICE`) drives client nav and feature gating. ⚠️ In Thymeleaf **`th:if` outranks `th:with` (precedence 300 vs 800)** — both on one element makes the `th:with` vars read as null inside the condition, which has already taken the whole client side down for every participant type.
</file_map>

<paved_path>
## ARCHITECTURE (PAVED PATH)

### Layer Structure
1. **Controller** - Thin, routing only. Delegate all logic to services.
2. **Service** - Business logic. Transaction management here.
3. **Repository** - Data access via Spring Data JPA.
4. **Domain** - JPA entities with soft delete (`@Where(clause = "deleted is null")`).

### Controller Pattern
```java
// View controllers return Thymeleaf template names
@Controller
@RequestMapping("/client/transactions")
public class ClientTransactionController {
    @Autowired private TransactionService transactionService;

    @GetMapping
    public String list(Model model) {
        model.addAttribute("transactions", transactionService.getAll());
        return "client/transactions";  // templates/client/transactions.html — the client folder is FLAT
    }
}

// API controllers return ResponseEntity
@RestController
@RequestMapping("/api/client/transactions")
public class ClientTransactionApiController {
    @PostMapping
    public ResponseEntity<?> create(@Valid @RequestBody TransactionDto dto) {
        return ResponseEntity.ok(transactionService.create(dto));
    }
}
```

### Service Pattern
```java
@Service
@Transactional
public class TransactionServiceImpl implements TransactionService {
    // Always use interface injection
    @Autowired private TransactionRepository transactionRepository;

    // Transactional by default, readOnly for queries
    @Transactional(readOnly = true)
    public List<Transaction> findByStatus(TranStatus status) {
        return transactionRepository.findByStatus(status);
    }
}
```

### Entity Pattern
```java
@Entity
@Table(name = "transactions")
@Where(clause = "deleted is null")  // Soft delete filter
public class Transaction extends BaseEntity {  // Extends for id, created, modified, deleted
    @Enumerated(EnumType.STRING)
    private TranStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "participant_id")
    private Participant participant;
}
```

### Approval Workflow Integration
When creating features requiring approval:
1. Persist the entity, then build a `QueuedAction` (action type from `Action` enum, `ActionStatus.PENDING`, `resourceId` = entity id, `clientId`, `createdBy`).
2. Call `AuthorizationService.initiateAction(...)` — it persists the action and notifies approvers.
3. Check `actionResponse.getResponseCode()` — `"00"` means the action was queued.
4. For `SIMPLE` auth, immediately drive `initiateActionApproval(queuedAction)` (direct processing). For all other auth types, leave the entity `PENDING_AUTHORIZATION` and let approvers act; approval calls back into the service.

```java
// In service method after persisting the entity
var queuedAction = QueuedAction.builder()
        .action(Action.TRANSACTION)          // pick the matching Action enum value
        .status(ActionStatus.PENDING)
        .resourceId(transaction.getId())
        .clientId(WebUtil.getParticipantId())
        .createdBy(WebUtil.getUserId())
        .build();

// Amount-aware overload — pass amount + currency for amount-bearing actions (Transaction, Batch,
// CashInstruction, Standing Order). The impl computes the required TIERED tier from the amount and
// sets it on the action; non-TIERED participants ignore it. Use the no-arg overload for amount-less
// actions (add beneficiary, add/remove account).
var actionResponse = authorizationService.initiateAction(
        queuedAction, transaction.getAmount(), transaction.getCurrency());

if ("00".equalsIgnoreCase(actionResponse.getResponseCode())) {
    transaction.setStatus(TranStatus.INITIATED);
    if (AuthType.SIMPLE == participant.getAuthType()) {
        return authorizationService.initiateActionApproval(queuedAction);  // direct processing
    }
    // else: mark PENDING_AUTHORIZATION and notify approvers (scoped by department when segregation is on)
}
```

### Frontend Conventions (Paved Path)

**Reference files:** Copy patterns from `transaction-details.html` / `transaction-details.js` for detail pages, `transactions.html` / `transactions.js` for list pages.

#### Visibility — ALWAYS use helpers, NEVER direct jQuery
```javascript
// CORRECT — use helper.js functions
toggleElementVisibility('elementId');           // hide (default)
toggleElementVisibility('elementId', true);     // show
toggleElementsVisibility(['id1', 'id2']);       // hide multiple
toggleElementsVisibility(['id1', 'id2'], true); // show multiple
isElementVisible('elementId');                  // returns boolean

// WRONG — NEVER use direct class manipulation for d-none
$('#element').addClass('d-none');
$('#element').removeClass('d-none');
```

#### Date Formatting — single standard
```javascript
// ALWAYS this format, everywhere
moment(data).format("DD MMM YYYY HH:mm")   // → "06 Feb 2026 14:30"

// NEVER these
moment(data).format("MMM DD, YYYY HH:mm")  // American format
moment(data).format("YYYY-MM-DD")           // ISO format in UI
```

#### Action Button Styles
```html
<!-- Approve/positive actions -->
<button class="btn btn-soft-success">Approve</button>

<!-- Reject/cancel/destructive actions -->
<button class="btn btn-soft-danger">Reject</button>

<!-- Warning/archive actions -->
<button class="btn btn-soft-warning">Archive</button>

<!-- NEVER solid or outline for action buttons -->
<!-- btn-success, btn-danger, btn-outline-warning are WRONG -->
```

#### Status Labels — always humanize enums
```javascript
// ALWAYS replaceAll underscores before rendering — replaceAll, NOT replace
// (replace swaps only the first underscore: "TIER_1_APPROVED" → "TIER 1_APPROVED")
var label = data.replaceAll('_', ' ');  // "TIER_1_APPROVED" → "TIER 1 APPROVED"

// NEVER render raw enum values in badges
```

#### After-Action Feedback — toast before navigate
```javascript
// CORRECT — user sees feedback before page changes
displayToaster('Request processed', 'Action completed', 'success');
reloadPage();  // helper with built-in delay

// For navigation away from current page
displayToaster('Request processed', 'Item archived', 'success');
setTimeout(function () {
    window.location.href = '/target-page';
}, 2000);

// WRONG — immediate navigation, user never sees toast
location.reload();
window.location.href = '/page';
```

#### AJAX Patterns
```javascript
// POST/PUT always specify content type
contentType: 'application/json; charset=utf-8',

// Error handling — always use helper
error: function (xhr) {
    const message = getSafeErrorMessage(xhr, 'Default error message');
    displayToaster('Request failed', message, 'error');
}

// Null checks — use codebase helpers
if (!isNullOrUndefined(response)) { ... }
if (isSuccessfulResponse(response)) { ... }
```

#### XSS-Safe Rendering — escape user data before .html()
```javascript
// ALWAYS escape user-entered data (beneficiary names, aliases, narrations) when
// building HTML strings — raw interpolation into .html() is a stored-XSS hole
$(nTd).html(`${escapeHtml(displayAccount)} - ${escapeHtml(name)}`);   // helper.js
return '<small>' + escapeHtml(row.beneficiaryAccount) + '</small>';

// Rendering plain text? Prefer .text() — no escaping needed
$(nTd).text(displayAccount);
```

#### Form Submit State — always disable both buttons
```javascript
disableFormSubmit(true, submitBtn);
disableFormSubmit(true, cancelBtn);
// ... ajax call ...
// In success/error/complete: re-enable both
disableFormSubmit(false, submitBtn);
disableFormSubmit(false, cancelBtn);
```

#### Step-form wizards — wrap HSStepForm with `stepFormDirectionAware`
```javascript
// ALWAYS — helper.js. HSStepForm fires onPrevStep only for [data-hs-step-form-prev-options] buttons;
// the progress stepper's items are NEXT links, so a jump BACK through the stepper fires onNextStep and
// whatever onPrevStep resets — the "I confirm the details" tick, an authorization panel — silently
// survives the edit. Our progress bars are step-progress-static (not clickable), so that jump is only
// ever programmatic (a "Back to Details" recovery button clicking a stepper link) — the wrapper reads
// direction from the step that became active and runs onPrevStep first, so a wizard is correct either way.
new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', { validator, finish, onNextStep, onPrevStep }));
```

#### Mobile-First & Responsive (Paved Path)

The app is **mobile-first**: every screen MUST work at 375px (and landscape) with **no horizontal scroll** and comfortable (~44px) touch targets. A shared mobile layer — almost entirely in `static/css/custom.css`, breakpoint-scoped so **desktop is byte-for-byte unchanged** — already delivers this. Build ON it; do NOT reinvent responsiveness per page.

- **List tables → cards, automatically.** Any server-side list table built with `initServerSideDataTable()` (helper.js) reflows into stacked **label→value cards** below `md`: a `drawCallback` (`applyMobileCardLabels`) stamps each `<td>` with its column header as `data-label` and marks the table `.mobile-cards`; custom.css does the rest and re-applies on every page/search/sort. **NEVER hand-roll a responsive table or a sideways-scroll wrapper for a list** — just use `initServerSideDataTable` and give columns **humanised headers** (they become the card line labels — no abbreviations like "Source Acc").
- **OTP entry → shared fragment.** The six code boxes come from `fragments/otp-input.html` — include with `<div th:replace="~{fragments/otp-input :: otpRow}"></div>`. Standard ids `#otp-input` / `twoStepCodeInput1-6` / names `code1-6`; wire with helper.js `initializeOtpEvents(container, hiddenInput, helperTextId)` and keep your page's own hidden `authCodeInput`. **NEVER inline a new 6-box OTP row** — reuse the fragment.
- **Assets MUST use Thymeleaf `@{}`.** The app content-hash-versions `/**` with a **365-day** cache, so a plain `href`/`src` to any local `/css`, `/js`, `/vendor`, `/img`, `/svg` is **frozen for a year** after it changes. Always `th:href="@{/css/…}"` / `th:src="@{/js/…}"` — never a plain local URL. (External URLs like Google Fonts stay plain.)
- **Reuse the shared responsive rules** already in custom.css (don't duplicate): search boxes use `max-width` (never `min-width`); page banners shrink + vertically-centre the title on phones; the global toast pins on-screen and above modals (`z-index:1090`); modals are centred + capped + internally-scrollable below sm and in landscape; pagination wraps; `.account-actions`/`.confirm-actions` stretch to 44px targets.
- **Design lens = house style wins.** Use the `frontend-design` skill as the quality/legibility lens (hierarchy, spacing, alignment, tap targets, humanised labels, empty/error/loading states) — NOT a licence for a new aesthetic. Model from the closest canonical page.
- **Breakpoints:** phone rules `@media (max-width: 575.98px)`; card-view `max-width: 767.98px`; the modal rule adds `,(max-height: 600px)` to catch landscape. **Verify every UI change at 375px, 414px, and landscape.**
</paved_path>

<patterns>
## PATTERNS

### Authentication & 2FA
```java
// Get current authenticated user from security context
AuthenticatedUser user = (AuthenticatedUser) SecurityContextHolder
    .getContext().getAuthentication().getPrincipal();
String participantId = user.getParticipantId();

// Request 2FA token for sensitive operations
tokenService.generateAndSendToken(user.getId(), TokenDeliveryChannel.EMAIL);

// Validate 2FA token
boolean valid = tokenService.validateToken(user.getId(), tokenValue);
```

### Transaction Status Flow
`TranStatus` (`domain/enums/TranStatus.java`) — full set:
`ABORTED, ERROR, PENDING, EXPIRED, APPROVED, REJECTED, COMPLETED, CANCELLED, INITIATED,`
`PENDING_VERIFICATION, PENDING_BULK_DEBIT, PROCESSING_BULK_DEBIT, SCHEDULED, SUBMITTED, PROCESSING,`
`AUTH_APPROVED, BULK_DEBIT_FAILED, BULK_DEBIT_APPROVED, PARTIALLY_APPROVED`

```
Single transfer:  INITIATED → (approval) → AUTH_APPROVED → PROCESSING → COMPLETED
Bulk / batch:     INITIATED → AUTH_APPROVED → PENDING_BULK_DEBIT → PROCESSING_BULK_DEBIT (a node
                  atomically CLAIMS the batch — BatchService.claimForBulkDebit, so two nodes never
                  debit it twice) → BULK_DEBIT_APPROVED → COMPLETED
                                                              ↘ BULK_DEBIT_FAILED
Tiered / partial: ... → PARTIALLY_APPROVED → (remaining tiers approve) → AUTH_APPROVED → ...
Standing order:   tracked by its OWN StandingOrderStatus enum; each occurrence is emitted as a
                  normal INITIATED transaction. TranStatus.SCHEDULED is UNUSED (zero refs in src/main).
Terminal:         COMPLETED, REJECTED, CANCELLED, EXPIRED, ERROR, ABORTED

Rejection: Any non-terminal state → REJECTED
Error:     Any non-terminal state → ERROR
```
When adding a value, update `TranStatusTest`'s terminal/intermediate partitioning (it fails on purpose to force the decision).

### Batch Processing
```java
// CSV upload. Parsing lives in the SERVICE, via the core lib's Util.readCsv / Util.readCsvByHeader
// (header-mapped for multi-source). NEVER hand-roll CSV parsing — and note FileUtils is an EXPORT
// helper (PDF/CSV out), it does not parse.
@PostMapping("/upload")
public ResponseEntity<?> uploadBatch(@RequestParam("file") MultipartFile file,
                                     @RequestParam String batchReference) {
    return ResponseEntity.ok(batchService.processBatchUpload(file, batchReference, ...));
}
```

⚠️ **Every DESTINATION account a client sends from a file or a form goes through `AccountNumbers`** (`util/`):
`normalize` REPAIRS what is unambiguous (visible/invisible spacing, a leading `'`/`` ` `` text marker, a
trailing `.00` — the digits are intact, so refusing it only bounces the client back to Excel), then
`defect(value, Source)` REFUSES what cannot be repaired (`9.14E+12` has already LOST digits; `287.5` is an
amount), any other stray character, and a value with no digit at all (a NAME in the account column — a shifted
file; after `normalize` "Rollett Bradley" is otherwise a plausible alphanumeric account). `Source.FILE` /
`Source.FORM` picks the remedy the message ends with ("format the column as Text" vs "enter the account
again") — never tell someone who typed into a form to re-save a file. The repaired number is what the approver
sees — nothing changes after approval. Four entry points, ONE rule: `validateEntryAccounts` on batch upload
(beneficiary account on every batch type + the source column on multi-source rows, with a row number),
`validateTransaction` on every `TranType.TRANSFER` (payments are excluded — a ZIMRA assessment number is not an
account), `validateAndGetParticipant` on beneficiary creation, and `StandingOrderServiceImpl.initiate` — PLUS
`executeOrderLocked`, because each occurrence is built from the STORED order and saved DIRECTLY, never through
the transfer form, and an order saved before the guard existed would otherwise pay a mangled account every
month: a defect there PAUSES the order before any row is written (no retry can succeed) and emails the
initiator; the occurrence itself carries the `normalize`d number. Not covered, deliberately: the back-office
batch flow's hand-typed SOURCE account (`batchSourceAccountId`) and the BO transfer's source — debit side, a bad
value fails at BankersRealm without moving money. Nothing downstream can repair a destination — a salary file
with 17 such rows was debited and bounced by Nedbank days later (26 Aug 2026) — so a new account-bearing input
MUST call both, and NEVER widen `ACCEPTED` without checking the rails accept the new character.

### Notification Emails — free text and deep links
Bodies are hand-built HTML strings in `ServiceUtils`. Two rules, both load-bearing:

```java
// 1. ESCAPE every free-text / user-supplied value. Raw interpolation into an email body is an
//    HTML-injection hole into staff and client mailboxes — a maker can plant a phishing anchor
//    in the very email approvers are trained to trust.
emailBuilder.append(String.format("<h4>Reason: %s</h4>", escapeEmailHtml(request.getReason())));

// 2. CLICKABLE deep links MUST come off serviceConfig.getAppBaseUrl() (service-config.app-base-url),
//    never a hardcoded host. The base URL is per-environment; a hardcoded one walks a dev or UAT
//    recipient into PRODUCTION. Canonical example: the password-reset link in UserService.
//    ServiceUtils is static, so pass the base URL in from the calling service (which has the bean).
var link = appLink(appBaseUrl, "back-office/stp/messages/" + request.getSwiftMessageId());
```

⚠️ The ~40 **decorative** `https://banking.innbucks.co.zw` strings in `ServiceUtils` (the footer line
and the logo `<img src>`) are deliberately hardcoded and stay that way — the logo must resolve from
the recipient's mail client, which cannot reach an internal host. Only **links a human clicks**
move to `appBaseUrl`.

⚠️ **Prefer NO clickable link at all.** Every established email (~30 builders) tells the reader where
to log in and prints the site address as plain text; bank staff are trained never to follow a link in
an email that asks them to sign in, and an internal email that does exactly that undoes the training
(user, 2026-09-07). The STP and client-change notices were de-linked for that reason. A new
back-office email names the screen ("open Client Approvals", "under RTGS → STP Messages") and relies on
the subject's short reference. `appLink` currently has NO caller in `src/main` — kept for the day a link is genuinely warranted, and then it MUST be built off `appBaseUrl`.

### Caching Pattern
```java
@Cacheable(value = "exchange-rates", key = "#currency")
public ExchangeRate getRate(String currency) {
    return authProfileService.getExchangeRate(currency);
}

// Cache TTLs live in src/main/resources/hazelcast.yaml — CacheConfig.java only LOADS that YAML
// and registers metrics; changing a TTL means editing the YAML, not the Java.
// - exchange-rates: 32 min · available-banks / statement-data / statement-references: 12 h
// - account-inquiry / utility-inquiry: 5 min · eligiblePermissions / account-branches / userCache: 1 h
// - audit-stats: 2 min
```

### Scheduled Jobs
```java
// Money-path jobs run on a property-overridable fixedDelay (NOT a business-hours cron) and are
// guarded — a Hazelcast FencedLock or an atomic status claim — so two nodes never process a row twice.
@Scheduled(fixedDelayString = "${app.job.schedule.pending-bulk-debit-batches:4500}",
        initialDelayString = "5000")
public void processPendingBulkDebitBatches() { ... }

// Cron form is for WINDOWED / report jobs only:
//   "0 */5 9-11 ? * MON-FRI" (SWIFT messages) · "0 0 8 * * MON-FRI" (daily reports)
```

⚠️ **A job's queued save of a row is a STALE SNAPSHOT, and core's `put()` is a field OVERLAY with no
optimistic-lock protection inside a `@Transactional` service** (`get()` returns a managed entity, so the
copied `@Version` is ignored). Unguarded, the snapshot's non-null fields silently win over whatever the
row became while the save sat in the `ob-async` queue — that wrote `PROCESSING` back over a completed,
bank-answered batch child and stuck a 6,000-entry prod batch (2026-08-28). Rules: (1) every
`updateTransactionAsync(snapshot, expectedCurrentStatus)` names the status the caller loaded/claimed the
row in — the save locks the row, compares, and DROPS the write with a loud log if it moved; (2) a
sweeper that only needs to add a child row (the SAF job) writes THAT row and never re-saves the parent;
(3) the batch summary buckets partition every child (pending is by EXCLUSION, failed is NULL-safe) and
the reporter settles an answered-but-`PROCESSING` non-ZIPIT child via `settleAnsweredProcessingChildren`,
so a lost status write can no longer hold a batch open — EXCEPT a held wallet line, which it skips on purpose
(see the Held wallet legs bullet): that one holds its batch open until it is settled. Diagnostic + recovery SQL for a stuck batch:
`docs/db/stuck-batch-diagnose.sql`.

⚠️ **A refund that follows from an upstream's answer is queued by the DISPATCH, as the answer arrives and
BEFORE that answer is saved** — `giveBackDeclinedBankToWallet` (a bank-to-wallet's bank debit, or a batch
entry's share), `queueWalletDebitRefund` (a wallet-to-bank's wallet debit). `processFailedTransactions` is
only the net under them: it looks back 2 h from when a payment was **captured**, so it never found one that
waited longer than that for its approver (debited, declined, never refunded — until 2026-12-01), and it has no
claim. It finds a declined credit by its saved answer and by there being no reversal row, which is why the row
is written first. `009` ("still being processed") is never a refusal, whatever the reversal lists say: the
line is held, and a reversal queued then would be sent the moment it was settled as paid — refused at the
dispatch AND in `processFailedTransactions` (the answer is saved a beat before the hold). And
`processPendingReversals` never sends a reversal for a payment that reads paid (`ABORTED`, ERROR), and makes a
row written in the last two minutes wait a run while its payment still reads `PROCESSING` — `put()` copies the
primitive `debitReversed=false` from the dispatch's snapshot, so a reversal that completed before the
payment's final save would have its "given back" mark overwritten.

⚠️ **A second leg that was never SENT gives the first leg back; one that was sent and not answered is HELD.**
`processBankToWallet` / `processWalletToBank` track `moneyTaken` and `creditHandedOver`; when the first leg
took the money and the second provably never left (`WalletLegOutcome.mayHaveLeft` false) or something failed
here between the two, the outer catch calls `giveBackUnsentBankToWallet` / `giveBackUnsentWalletToBank` — a
bank debit's `DEBIT_REVERSAL`, a batch entry's refund (only with `bulkEntryRefundEnabled`), a wallet debit's
reversal (only with `walletDebitReversalEnabled`, never a batch line), else an ERROR and an audit record naming the transfer as owed — or, while `NeverLeftProof` does not hold, as something to CHECK: the give-back was refused because "never sent" proves nothing then, so "owed" would say what the system declined to believe.
No answer list is read: there was no answer. Kill switch `serviceConfig.unsentSecondLegGiveBackEnabled` ships
**ON**. Before 2026-12-01 such a transfer ended failed with the money gone, which is what a transfer approved
while the second service was down or restarting would have met. Never widen this to a leg that MAY have left:
an empty reply and a read timeout are holds, and a refund on top of a credit that landed pays twice.
Two rules keep that true: (1) `config/NeverLeftProof` — "never left" is read from the LAST failure, so it
proves nothing unless a request is sent once; it checks at start-up that nothing gives a POST to a money rail
a second attempt (load-balancer `retry-on-all-operations`, a Feign `retryer`, another Feign HTTP client) and
FAILS CLOSED, so `givesUnsentSecondLegBack` is false and the log says why. (2) `answered(reply)` — a reply with
NO RESPONSE CODE is no answer (`TransactionDto` ignores unknown fields, so a gateway's error page parses into
one): held on all four wallet-crossing calls and on a single-request transfer. Never pass a code-less upstream
reply on as a refusal — `refundsWalletDebit(line, null)` means "back office established it" and refunds
(`creditHeldWalletToBank`, the credit resumed after a hand-confirmed wallet debit, did exactly that until
2026-12-01).

### Error Handling
```java
// Global exception handling in GlobalControllerAdvice
@ControllerAdvice
public class GlobalControllerAdvice {
    @ExceptionHandler(EntityNotFoundException.class)
    public String handleNotFound(Model model) {
        return "error/404";
    }
}

// Service-level validation
if (transaction == null) {
    throw new EntityNotFoundException("Transaction not found");
}
```
</patterns>

<critical_notes>
## CRITICAL NOTES

### Security
- **2FA Required** - All sensitive operations require 2FA token validation
- **Session Limits** - Max 1 concurrent session per user (configurable via `serviceConfig.userMaxConcurrentSessions`)
- **The admin portal's frontend reads this application through two additions, and nothing else** - (1) `GET /api/auth/session` (`AuthSessionApiController`): the CSRF token, the code step's action id/reference/channel after the password, and — only once the code is passed — who the person is and their permissions. Sign-in itself is still the form post to `/auth/login` (read the redirect), the code `POST /api/multi-factor-auth`, terms `POST /api/user/acceptTerms`; the CSRF token CHANGES at sign-in (new session), so read it again. (2) `web/PageDataInterceptor`: any staff page (`/`, `/back-office/**`, `/admin/**`, `/user/profile`, `/exchange-rates`, `/support`) asked for with `Accept: application/json` answers with its model as JSON, from the same address, through the same security rule and the same controller — no page controller is changed, so the admin portal shows what the back office shows. ⚠️ A JPA entity is NEVER written out (it can carry what the template hides, e.g. a password hash): it is left out and named in `_omitted`; the data has its own API (e.g. `allRoles` → `/api/admin/role/paginated`). A controller that redirects still redirects. Every action already has an API.
- **Staff-only deployment (the admin portal)** - `serviceConfig.staffOnly` (default off, restart needed). `security/StaffOnlyGate` runs INSIDE the sign-in provider, after the password: a customer with the right password gets `StaffOnlyRefusal` (a `BadCredentialsException`, so the login page words it as a wrong password, and no one-time code is sent), which `AuthenticationEventListener` records but does NOT count towards the lockout. Staff = home participant is `BACK_OFFICE`, read from the database; fails closed, never decided by a role or permission. The client page rule in `SecurityConfig` becomes `NOBODY` — one list, so a new client tree is covered by both. ⚠️ A customer created on a staff-only deployment gets a welcome email whose set-password link points at `appBaseUrl`; on the admin portal that address is internal, so the link must point at wherever customers sign in
- **Account Lockout** - 3 failed attempts = account locked (configurable via `console.auth.maxLoginAttempts` — NOT a `serviceConfig` key). The lock is **permanent**: there is no timed auto-unlock, only an admin `unlockCredential`.
- **BCrypt** - Password hashing with 12 rounds
- **Actuator** - arrives transitively from `core` (NOT in this pom) on the management port; `SecurityConfig` opens ONLY health + info (`EndpointRequest`) and **denies** every other endpoint — never "authenticated" (a signed-in client is authenticated) and never a bare `"/actuator/**"` permit (`SecurityConfigCoverageTest` pins it). Widening `exposure.include` in config-vault opens nothing until that rule changes.

### Transaction Rules
`AuthType` (`domain/enums/AuthType.java`): `SIMPLE, BASIC, EXTENDED, TIERED`.
- **SIMPLE** auth = direct processing, no approval
- **BASIC** auth = single approver (Maker-Checker)
- **EXTENDED** auth = dual approvers (Maker-Verifier-Approver)
- **TIERED** auth = amount-banded approval tiers — the required tier is derived from the action amount (see `ApprovalTierService`); callers pass amount + currency to `initiateAction(...)` so the tier is computed. Batch/basket actions determine the tier from the **basket total**, not per-entry amounts.
- **Bulk Debit** - Batch transactions debit from single source account. Available to **every** batch type (`INTERNAL_TRANSFER`, `RTGS_TRANSFER`, `ZIPIT_TRANSFER`); multi-source always forces `INDIVIDUAL` (no single account to debit). The basket is debited once, then each child is credited WITHOUT a second debit — how, depends on the type:
  - **INTERNAL** — child dispatched as `BULK_DISBURSEMENT`; bankers-realm pays it out of the bulk pool.
  - **RTGS** — basket debited as `TRANSFER+RTGS` (→ **RTGS suspense**, *not* `INTERNAL_BULK_DEBIT`, which funds a pool the credits never draw from). The child **skips the bank debit entirely** (`processRequest`) — RTGS's bank leg IS only the debit; the credit is a per-entry **Trustlink notification** (`processPendingSwiftMessages`).
  - **ZIPIT** — basket debited as `TRANSFER+ZIPIT` (→ ZimSwitch suspense) via `postZipitBulkDebit` (must bypass `processRequest`, which routes all ZIPIT to zimswitch); child sent `preApproved=true` so zimswitch skips its debit leg.
- ⚠️ **DISPATCH SERIALIZATION — one posting at a time per contended bank row.** `processPendingBatchTransactions` groups rows by `dispatchGroupKey`; a group runs sequentially, groups run in parallel on `batchProcessorThreads`. Bank-sourced INDIVIDUAL debits key on their **source account**; bulk INTERNAL children key on **`bulk-pool:<currency>`** — every one, whoever the payer, is debited from bankers-realm's ONE bank-to-wallet suspense GL of that currency. Bulk RTGS / ZIPIT / BANK_TO_WALLET children post nothing to core banking at dispatch and get their own group. Wallet-sourced entries also get their own group, BUT their `WALLET_TO_BANK` credit leg posts to BR from the wallet-to-bank suspense — left parallel only because deadlocks there are rare; pool it the same way if that changes. NEVER parallelize a high-volume flow that posts to a shared bank row: concurrent postings deadlock BR (SQL Server 1205 → `002`). Exempting bulk INTERNAL children (2026-08-16) failed 90–250 lines of every payroll run until 2026-10-09, and a client re-upload of the rejects paid 113 people twice. Serialization holds only while ONE node dispatches (`app.scheduling.enabled`; the FencedLock is best-effort).
- ⚠️ **REFERENCE RULE — a basket's children may share the ONE bulk-debit reference ONLY for INTERNAL.** Anything sent upstream to **another bank** (RTGS, ZIPIT) MUST carry its **own** reference: downstreams dedup on the reference we send, so a shared one makes every child after the first look like a retry of the first and **only ONE beneficiary in the basket ever gets paid**. Enforced in `processApprovedTransaction`'s `outgoingReference`. The basket stays linked to each child via `debitReference` (and recon's daily extract emits both — see `ReconReportCsvHeader`).
- ⚠️ **No per-entry refund from a basket debit.** Bulk debit reversals are disabled (`processFailedTransactions` → `ABORTED`, manual intervention), and reversing the basket debit would unwind the *whole* basket. A child failing after the basket debit strands its funds in the relevant suspense until back office moves them by hand; ZIPIT logs a loud error naming child/batch/amount/source. **The one exception ships OFF**: `serviceConfig.bulkEntryRefundEnabled` + `util/BulkEntryRefund` hand ONE entry's share back for an INTERNAL basket debited from a bank account — a `BULK_DISBURSEMENT` of that entry's amount from the pool to the paying account, NEVER a reversal of the basket's debit and never `INTERNAL_BULK_CREDIT`. A payout the bank refuses with nothing queued (a code NOT on that list, or the switch off) may still have been made, so it is said as something to check (`bulkPayoutRefundIsBackOffices`: `TRANSACTION_REFUND_NOT_AUTOMATIC` always, the ERROR line only while the switch is on). The `BULK_DEBIT_REVERSAL` row is written `PENDING` where the entry is known unpaid — by the dispatch (the bank refused its payout with a code in `bulkEntryRefundResponseCodes`; the wallet declined its credit with a code in `reverseDebitOnlyResponseCodes`, queued in `processBankToWallet` BEFORE that answer is saved; it failed the dispatcher's own check after the debit) or by the settle of a held entry as DECLINED — and **NEVER by `processFailedTransactions`**: that job has no claim (two schedulers would each write a row, and each row is a payout) and only looks back 2 h from UPLOAD, so with the switch on it still writes a bulk row `ABORTED`. `TransactionProcessor.refundBulkEntry` sends it ONCE — payouts of a basket share its reference, so anything but `000` ends it `ABORTED` (never retried; only a request that provably never left stays `PENDING`; the row is marked as sent before the request goes). Before sending it re-reads the entry (still `PROCESSING` = its outcome is not saved yet → the row waits, a try each run), refuses an entry with MORE THAN ONE refund row (⚠️ `saf_transactions`' unique constraint leads with `deleted`, NULL on live rows, so it stops nothing) and runs `BulkEntryRefund.refusal`; it posts under the dispatch run's own FencedLock (`DISPATCH_LOCK` — the refund hits the same pool row as every payout), and one refund the bank cannot be asked ends that run's refunds. An entry that ended `ERROR` is never refunded automatically.

### Beneficiary Rules
- **`create()`** triggers immediate 2FA for SIMPLE auth (standalone creation from Beneficiaries page)
- **`createFromTransaction()`** NEVER triggers immediate 2FA (avoids conflict with transaction's own 2FA flow)
- **Immutable** - Beneficiaries cannot be edited after creation; archive and create new
- **Limit** - ONE global cap applied per client (there is no per-client override): the `MAX_BENEFICIARIES_PER_CLIENT` System Setting, falling back to `serviceConfig.maxBeneficiariesPerClient` (code default 30; live overrides it on config-server). Counts non-archived rows only

### Known Issues (see docs/guides/potential-issues.md)
- **Clear text token logging** - 2FA tokens logged if `serviceConfig.logClearToken = true`
- **Username enumeration** - Login error reveals if username exists
- **No rate limiting** - Endpoints lack request throttling

### External Service Dependencies
- **BankersRealm** - Core banking, RTGS transactions
- **Veengu** - Wallet-to-bank, bank-to-wallet operations
- **ZimSwitch (zimswitch-integration)** - ZIPIT instant interbank sends. Online-banking stays thin (like RTGS): `TransactionServiceImpl.processRequest` routes `ExtendedTypeDto.ZIPIT` to `ZimSwitchClient.postTransaction` (never `bankClient`); zimswitch-integration orchestrates BOTH legs and owns all reversals. ZIPIT responses are code-driven (`resolveZipitStatus`): `000`→COMPLETED; **only the genuinely AMBIGUOUS outcomes stay PROCESSING** (`009` still processing, `096` system error, `094` duplicate reference, or a missing code) for the poller to settle; **every other code is ERROR** — including `006` (definitive failure, zimswitch owns the reversal) and pass-through debit declines like `051`. ⚠️ Do NOT read this as "else stay PROCESSING": leaving a definitively-failed send in PROCESSING makes it permanently, badge-lessly "in flight" in the UI. Settled by the reconciliation poller (`TransactionProcessor.reconcileProcessingZipitTransactions` → ENQUIRY, never a resend — a resend duplicates to `094`).
  - ⚠️ **The poller gives up.** Each ENQUIRY bumps `Transaction.reconciliationAttempts` and the poller query filters on it. Past `zipitReconciliationEscalationHours` (24h) back office is warned by a loud, throttled log; at `zipitReconciliationMaxAttempts` (1440 ≈ 48h) the row is **parked** — one final once-only ERROR log, never polled again, status stays `PROCESSING` because that IS the truth (only back office can settle it against the switch). Without the cap, a row zimswitch answers `009` for forever (a `DEBIT_FAILED` row) sits at the head of the oldest-first, page-limited queue and starves newer sends.
  - 📏 **A failed TRANSACTION takes `006` (`TRAN_PROCESSING_ERROR`), NEVER two-char `96`** (`SYSTEM_ERROR` is approval-workflow only) and **NEVER `096`** — that is zimswitch's code for an outcome it does not yet know. One string meaning both "it failed" and "we don't know" is how a stranded payment ends up looking settled.
  - Gated by `ClientFeature.ZIPIT` (per client TYPE + per-client override, on the admin Client Features screen; ships OFF/OFF, no restart), migrated off the old `ZIPIT_ENABLED` system flag; bank-account sources only.
- **AuthProfileInterface** - Banks list (incl. ZIPIT eligibility via `BankTranType.ZIPIT`), exchange rates
- **Config Server** - Centralized configuration

### Database Conventions
- All entities use **UUID** primary keys
- **Soft delete** via `deleted` timestamp column
- **Audit columns** - `created` + **`updated`** (`@UpdateTimestamp`) on all entities, from `core`'s `AbstractEntity`. There is **no `modified` column** — do not write one into a query.
- **Indexes** required on: `participant_id`, `status`, `created`
- **Enum CHECK constraints SELF-HEAL — adding an enum value needs NO deploy SQL.** `EnumCheckConstraintReconciler` (a `CommandLineRunner` at `HIGHEST_PRECEDENCE`, so it runs before seeding) walks the JPA metamodel every boot and rebuilds the CHECK on every `@Enumerated(EnumType.STRING)` column from **the enum values ∪ the values already on disk** (`NOT VALID`, widen-only — so a renamed constant's historical literal is never rejected). Postgres only; no-ops on H2. ⚠️ This repo is therefore an **exception to the global "enum CHECK needs a one-time ALTER" rule** — do not hand-write that SQL here.
- ⚠️ **A new NOT NULL primitive/enum column still needs `@ColumnDefault`.** That trap is unrelated to the CHECK and is still live: ddl-auto emits `ALTER TABLE … ADD COLUMN … NOT NULL`, which PostgreSQL rejects on a table that already has rows, and the app will not boot.

### Template Conventions
- Layouts in `templates/layouts/`
- Fragments in `templates/fragments/`
- Role-specific views: `templates/{client|admin|backoffice}/`
</critical_notes>

<workflow>
## COMMON WORKFLOWS

### Adding a New … (Transaction Type / Approval Action / Scheduled Job / API Endpoint / Service Request Type)
Step-by-step recipes → **the `add-feature-recipes` skill**. The two Definition-of-Done checklists below
always apply on top of whichever recipe you follow.

### Auditing Any New Feature (Checklist)

**This is part of the Definition of Done for every feature that changes state.** This is a bank: if a
feature can move money, change who can move money, or change what the system will do, it MUST leave a
record. An unaudited action is invisible to the people whose job is to answer *"who did this?"* — and
nobody notices it is missing until the day they need it and it is not there.

**The one rule:** publish through `AuditEventPublisher`. NEVER touch `AuditLog` or `AuditLogRepository`
directly — the publisher captures the user/IP/session on your thread, routes the write, swallows its own
failures (audit must never break a business flow) and honours the `AUDIT_ENABLED` kill switch.

| Step | What to do |
|------|-----------|
| **1. Name the actions** | Add values to `AuditAction` (`domain/enums/`). Each value carries its `AuditCategory` — they cannot drift apart. **No SQL needed:** the production table deliberately has no enum CHECK constraint. |
| **2. Approvals — map, don't publish** | If the feature is approvable, map its `Action` in `audit/ApprovalAuditActions.java` (resource type + approved/verified/rejected). Approvals are audited **ONCE, CENTRALLY, in `ApprovalDelegator`**. **NEVER publish an approve/verify/reject from a service** — you will double-record it. `ApprovalAuditActionsTest` fails the build if a new approvable `Action` has no mapping. |
| **3. Everything else — publish it yourself** | The service owns the rest of the lifecycle. For an amount-bearing resource that is normally: **initiated, cancelled, completed, failed**. Publish where the entity actually changes state, not in the controller. |
| **4. Pick the right method** | `publishSuccess(action, resourceType, resourceId, details)` · `publishFailure(action, reason, details)` · `publishDenied(action, reason, details)` (refused before it ran) · `publishChange(action, type, id, before, after)` (records the fields that changed). |
| **5. Say what happened** | Put the business context in `details` — amount, currency, accounts, reference, counts. A record that says only "a transaction was initiated" answers nothing. `AuditSanitizer` masks it: credentials (`password`, `token`, `otp`, …) are dropped entirely, identifiers (`account`, `pan`, `msisdn`, …) keep their last four characters. Never hand it a raw token anyway. |
| **6. Test it** | Assert the event is published — the service tests mock `AuditEventPublisher` and verify the action, result and key details. A feature whose audit record is untested is a feature whose audit record will silently disappear in a refactor. |

```java
// In the service, after the entity's state is persisted. resourceType comes from the service's own
// AUDIT_RESOURCE_TYPE constant, so every record about a Transaction says "Transaction".
auditEventPublisher.publishSuccess(AuditAction.TRANSACTION_INITIATED, AUDIT_RESOURCE_TYPE,
        transaction.getId(), transactionDetails(transaction));
```

**Two rules that are load-bearing — do not "tidy" them away:**

1. **Publish on the CALLER's thread, never inside the async listener.** The publisher copies the current
   user, IP, session and user-agent into the event at publish time. Those live in thread-locals that no
   longer exist on `ob-audit-*`. Anything not captured then is lost forever.
2. **Publish a FAILURE *before* the throw that rolls the transaction back.** A `SUCCESS` published inside
   a transaction waits for the commit (a change undone by a rollback must not be recorded as if it
   happened); a `FAILURE`/`DENIED` is written immediately, precisely because the rollback is coming. Get
   this backwards and the failures you most want to see are the ones that never get recorded.

Ops-facing consequences worth knowing: the trail's health (recording on/off, last record, fallback
backlog, partition runway) is on `/admin/audit/dashboard` — **every failure mode of an audit trail is
silent**, so that screen exists to make "the trail stopped" look different from "a quiet day".

Full guide, including how the fallback file and the monthly partitions work: [docs/guides/audit-trail.md](docs/guides/audit-trail.md).

### Adding Any Feature with UI (Checklist)
Every feature that touches templates or JS MUST pass this — it is **part of the Definition of Done**. A UI change is NOT "done" until it also passes on mobile; **mobile usability is a release gate, guard against regressions.**

Reviewing/polishing a BUILT screen (UI sign-off, design review, "works but feels off") → **the
`ui-critique` skill**: five focused passes in a fixed order (a11y → hierarchy → content → states →
paved-path/mobile), each pass's defects fixed before the next runs.

| Check | Rule |
|-------|------|
| **Visibility** | All show/hide uses `toggleElementVisibility()` / `toggleElementsVisibility()` — zero direct `.addClass('d-none')` |
| **Dates** | All `moment().format()` calls use `"DD MMM YYYY HH:mm"` |
| **Buttons** | Action buttons use `btn-soft-*` family (`btn-soft-success`, `btn-soft-danger`, `btn-soft-warning`) |
| **Status labels** | All enum badge text calls `.replaceAll('_', ' ')` before rendering (`replaceAll`, not `replace` — handles multi-underscore enums) |
| **After-action** | All success paths call `displayToaster()` before `reloadPage()` or `setTimeout` redirect |
| **Error handling** | All AJAX errors use `getSafeErrorMessage(xhr, default)` + `displayToaster()` |
| **XSS escaping** | All user-entered data interpolated into HTML strings passes through `escapeHtml()` (helper.js) |
| **Form submit** | Both submit and cancel buttons disabled during AJAX via `disableFormSubmit()` |
| **Reference file** | New JS was modeled from an existing canonical file (e.g. `transaction-details.js`), not written from scratch |
| **Mobile — no scroll** | Zero horizontal scroll at **375px and landscape**; wide/list data uses the auto card-view (`initServerSideDataTable`), never a sideways-scroll table |
| **Mobile — tap targets** | Primary controls are ~44px on touch; multi-button rows wrap/stack (don't clip); columns humanised (card line labels read cleanly) |
| **Mobile — OTP** | Any 2FA code entry uses the shared `~{fragments/otp-input :: otpRow}` fragment, not an inline 6-box row |
| **Assets versioned** | Every local css/js/img/vendor reference uses Thymeleaf `@{}` (never plain `href`/`src`) so updates bust the 365-day cache |
| **Verified on device width** | Change eyeballed at **375px + landscape** with the `frontend-design` lens; house style preserved (no new aesthetic) |
</workflow>

## DOCUMENTATION

- **[CHANGELOG.md](CHANGELOG.md)** - Version history and release notes

### Changelog Writing Style
CHANGELOG.md is read by non-technical users (bank staff, support teams). Format, voice and worked
examples → `~/.claude/CLAUDE.md` `## CHANGELOGS` (already loaded in every session).

Comprehensive documentation available in `docs/`:

- **[Architecture](docs/guides/architecture.md)** - System design, patterns, deployment
- **[Security](docs/guides/security.md)** - Auth, RBAC, 2FA implementation
- **[Data Model](docs/guides/data-model.md)** - Database schema and entities
- **[Integrations](docs/guides/integrations.md)** - External services (BankersRealm, Veengu)
- **[Configuration](docs/guides/configuration.md)** - Config-server keys and `serviceConfig` flags
- **[Caching](docs/guides/caching.md)** - Hazelcast caches and TTLs
- **[API Endpoints](docs/guides/api-endpoints.md)** - REST endpoint reference
- **[Scheduled Jobs](docs/guides/scheduled-jobs.md)** - Cron jobs and processing windows
- **[Potential Issues](docs/guides/potential-issues.md)** - Known issues and gotchas
- **[Role Access Matrix](docs/guides/role-access-matrix.md)** - Which permission reaches which screen
- **[Document Attachments](docs/guides/document-attachments.md)** - Upload sessions, categories, policies
- **[Authentication Flow](docs/flows/authentication-flow.md)** - Login, 2FA, session management
- **[Transaction Flow](docs/flows/transaction-flow.md)** - Transaction lifecycle
- **[Approval Workflow](docs/flows/approval-workflow.md)** - Multi-level approvals (SIMPLE/BASIC/EXTENDED/TIERED)
- **[Multi-Profile Access](docs/flows/multi-profile-access-flow.md)** - One login, several companies: switching, per-company mandates, approver-discovery union
- **[Batch Payment Flow](docs/flows/batch-payment-flow.md)** - CSV upload processing
- **[Standing Order Flow](docs/flows/standing-order-flow.md)** - Recurring payment scheduling
- **[Service Request Flow](docs/flows/service-request-flow.md)** - Client service requests

## TESTING

Every new feature MUST ship with tests. Stack, layout, per-layer paved paths, the coverage table and the
`mvn` commands → **the `testing` skill**.

⚠️ Coverage floors in `pom.xml` are a **ratchet: NEVER lower one** to make a build pass — add tests instead.

## QA COMMANDS

Build/run commands and the manual QA / smoke-testing paved path (drive scenarios through the UI, local
stack, app URL, QA credentials, dev-log OTP) → **the `manual-qa` skill**.
