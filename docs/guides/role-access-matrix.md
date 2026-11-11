# Role × Access Matrix — Back Office

What each back-office role can see and reach. Use this as the single reference when reviewing RBAC.

**Last verified:** July 2026 (re-derived from `SecurityConfig`, `SeededRole`, `sidebar.html` and
`corporate-client.html` after the permissions/roles migration), **partially refreshed 2026-08-28** for
invoice discounting and **2026-09-06** for client dual control: the Roles list, the sidebar rows, the
URL-guard rules and the in-page guards for both are current.

> ⚠️ **Still stale, flagged rather than silently left:** the ✓/✗ column tables below (sidebar, per-corporate
> tabs) predate the credit roles and have **no C / CS columns**. Read the Roles table and the URL guards —
> both current — as authoritative until someone rebuilds the column tables.

> **Read this first.** Back-office access is **permission-based**, not role-name-based. Every URL rule and
> every sidebar expression checks a **granular authority** (`hasAnyAuthority("ROLE_ADMIN", "BATCH_VIEW")`).
> The old `ROLE_BACK_OFFICE_*` bundles still exist in `SystemPermission` as `PermissionScope.LEGACY` rows so
> that pre-migration database records still resolve — but **nothing checks them**: zero URL rules, zero
> sidebar expressions. A user's access is exactly the union of the permissions in their assigned roles.
> Reason about access by **permission**; the role columns below are just the seeded bundles.
>
> **Client dual control IS in this build** (added 2026-09-06). Back-office onboarding and client
> maintenance — creating a client user, linking or unlinking an account, rewriting approval tiers,
> editing details or status, granting profile access, onboarding or deleting an individual — are
> **captured** and applied only after a second officer approves. Its permissions are `ONBOARDING_VIEW` /
> `ONBOARDING_INITIATE` / `ONBOARDING_APPROVE` and `CLIENT_MAINTAIN_INITIATE` / `CLIENT_MAINTAIN_APPROVE`;
> it has URL rules, a sidebar entry (**Client Approvals**) and in-page guards. The kill switch
> `service-config.onboarding-maker-checker-enabled` (**default false**) decides only whether a capture
> queues or applies immediately — **the permission rules apply either way**.
>
> **Invoice Discounting IS in this build** (corrected 2026-08-28 — the note that used to sit here said the
> opposite and was years out of date). Its permissions are `INVOICE_DISCOUNTING_VIEW` / `_PROCESS` /
> `_APPROVE` / `_EXPORT` / `_LIMITS` — note the prefix is `INVOICE_DISCOUNTING_*`, never `CREDIT_*` — and it
> has URL rules, a sidebar entry and a per-corporate tab. The client-facing half is additionally gated by
> `ClientFeature.INVOICE_DISCOUNTING`, which is a **feature** switch, not an access one: it decides whether
> a client may submit, never who in the bank may act.

---

## Sources of truth

When any of these change, the matrix below needs to be re-checked:

| Layer | File | What it controls |
|---|---|---|
| **URL guards** (server-side, 403 if denied) | `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java` | Hard access control. Authoritative. Locked by `SecurityConfigCoverageTest`. |
| **Permission catalog** | `src/main/java/zw/co/innbucks/online/banking/domain/enums/SystemPermission.java` | Every authority that exists, its scope (SYSTEM / BACK_OFFICE / CLIENT / LEGACY) and its domain label. |
| **Seeded roles** | `src/main/java/zw/co/innbucks/online/banking/domain/enums/SeededRole.java` | The eleven bundles inserted at startup. Ops may edit their permission sets at runtime; names are locked. ⚠️ Seeding uses `postIfNotFound`: a **new** role seeds complete on the next boot, an **existing** role's permission set is never repaired — widening one needs a `docs/db/` grant. |
| **Sidebar visibility** | `src/main/resources/templates/fragments/sidebar.html` | What appears in the left nav. All `hasAnyAuthority`. |
| **In-page guards** | `src/main/resources/templates/fragments/corporate-client.html` (per-corporate tabs), `fragments/client-change-banner.html` (outstanding-change badges on every client header) and individual page templates | Buttons / tabs / sections inside a page. |

---

## Roles

The eleven roles seeded by `SeededRole` at startup, with the short codes used in the tables below.
Roles are **data** — a custom role granting the same permissions gets the same access.

| Code | Seeded role | Permissions granted |
|---|---|---|
| **SA** | *(not a role)* `ROLE_ADMIN` | Hardcoded break-glass authority listed in **every** back-office rule. Deliberately not editable data — admin access cannot be lost to a bad role edit. |
| **T** | Teller | `CORPORATES_VIEW`, `TRANSFER_VIEW`, `TRANSFER_INITIATE`, `RTGS_VIEW`, `BATCH_VIEW`, `BATCH_INITIATE`, `ZIMRA_VIEW`, `ZIMRA_PROCESS` |
| **TS** | Teller Supervisor | Teller **+** `TRANSFER_APPROVE`, `RTGS_APPROVE`, `BATCH_APPROVE` |
| **O** | Operations Officer | `CORPORATES_VIEW`, `TRANSFER_VIEW`, `TRANSFER_INITIATE`, `RTGS_VIEW`, `BATCH_VIEW`, `BATCH_INITIATE` (no ZIMRA), `STP_MESSAGES_VIEW`, `RTGS_HOLIDAYS_VIEW`, `STP_MESSAGE_RESUBMIT_INITIATE`, `STP_MESSAGE_REPROCESS_INITIATE`, `STP_MESSAGE_REPAIR_INITIATE` (all three maker halves — repair's INITIATE moved here by ops decision 2026-08-19; every APPROVE half sits with Operations Supervisor) |
| **OS** | Operations Supervisor | Operations Officer **+** `TRANSFER_APPROVE`, `RTGS_APPROVE`, `BATCH_APPROVE`, `STP_MESSAGE_RESUBMIT_APPROVE`, `STP_MESSAGE_REPROCESS_APPROVE`, `STP_MESSAGE_REPAIR_APPROVE`, `STP_MESSAGES_EXPORT`, `WALLET_OUTCOME_PROCESS` (maker ≠ checker holds on every verb — nobody approves their own request; the CSV export sits at supervisor — the file carries client account numbers and names out of the system; settling an unconfirmed wallet transfer or utility payment refunds, credits or closes a payment on one person's word, so it sits here too. Existing environments need `docs/db/wallet-outcome-process-role-grant.sql` — seeding never updates an existing role) |
| **C** | Credit Officer | `INVOICE_DISCOUNTING_VIEW`, `INVOICE_DISCOUNTING_PROCESS`, `CORPORATES_VIEW` — reviews, holds and releases client-submitted invoices. **No `INVOICE_DISCOUNTING_LIMITS_MANAGE`**: reviewing invoices does not carry the right to size the facility they are drawn against |
| **CS** | Credit Supervisor | Credit Officer **+** `INVOICE_DISCOUNTING_APPROVE`, `INVOICE_DISCOUNTING_EXPORT` (the CSV carries client names and settlement accounts out of the bank, so export sits at supervisor — same split as rules 10 and 13k). Also **no** `_LIMITS_MANAGE` |
| **IB** | International Banking Officer | `TELEGRAPHIC_TRANSFER_VIEW`, `TELEGRAPHIC_TRANSFER_PROCESS` — telegraphic transfers only |
| **IBS** | International Banking Supervisor | IB **+** `TELEGRAPHIC_TRANSFER_APPROVE` |
| **SS** | System Support | **every** back-office `_VIEW` **+** `CORPORATE_USERS_MANAGE`, `PROFILE_ACCESS_MANAGE`, `CORPORATE_DETAILS_MANAGE`, `CORPORATE_ACCOUNTS_MANAGE`, `INDIVIDUALS_MANAGE`, `USERS_MANAGE`, `ZIMRA_PROCESS`, `ONBOARDING_INITIATE`, `CLIENT_MAINTAIN_INITIATE` (the maker half of client dual control rides with the manage permissions it now sits in front of — the same people still capture onboarding and client changes, they simply no longer apply them alone) |
| **SSS** | System Support Supervisor | System Support **+** `SYSTEM_SETTINGS_MANAGE`, `APPROVAL_TIERS_MANAGE`, `ROLES_MANAGE`, `DEPARTMENTS_MANAGE`, `RTGS_HOLIDAYS_MANAGE`, `ONBOARDING_APPROVE`, `CLIENT_MAINTAIN_APPROVE` (the checker half, mirroring the STP split — officer captures, supervisor decides. Maker ≠ checker still holds: a supervisor cannot approve their own capture) |
| **AU** | Auditor | **every** back-office `_VIEW`, and nothing else (read-only everywhere) |

**Held by NO seeded role** (granted per person from Admin → Roles; `SeededRoleTest.DELIBERATELY_ADMIN_ONLY`):
`AUDIT_EXPORT`, `INVOICE_DISCOUNTING_LIMITS_MANAGE`, and the bank's own tax pair `ZIMRA_TAX_PAY_INITIATE`
(register the bank's ZIMRA tax accounts + capture its tax payments) / `ZIMRA_TAX_PAY_APPROVE` (approve or
reject them). The pair is for named finance staff: never both to one person. Neither ends in `_VIEW`, so
the Auditor does not see the bank's ZIMRA tax screens (Payments menu) or its tax payments, and `ZIMRA_VIEW` / `ZIMRA_PROCESS` (front-counter
lookups, held by tellers) open none of them.

"Every back-office `_VIEW`" = `CORPORATES_VIEW`, `CORPORATE_ACCOUNTS_VIEW`, `CORPORATE_TRANSACTIONS_VIEW`,
`CORPORATE_AUTHORIZATIONS_VIEW`, `CORPORATE_USERS_VIEW`, `CORPORATE_BENEFICIARIES_VIEW`,
`CORPORATE_STANDING_ORDERS_VIEW`, `CORPORATE_DETAILS_VIEW`, `PROFILE_ACCESS_VIEW`,
`ONBOARDING_VIEW`, `TRANSFER_VIEW`, `RTGS_VIEW`, `TELEGRAPHIC_TRANSFER_VIEW`, `BATCH_VIEW`, `ZIMRA_VIEW`, `APPROVAL_TIERS_VIEW`,
`USERS_VIEW`, `ROLES_VIEW`, `DEPARTMENTS_VIEW`, `RTGS_HOLIDAYS_VIEW`, `STP_MESSAGES_VIEW`, `SYSTEM_SETTINGS_VIEW`,
`AUDIT_VIEW`.

⚠️ `INVOICE_DISCOUNTING_LIMITS_MANAGE` is held by **no seeded role either** — by request (2026-08-28),
because the credit team is still confirming who sizes facilities, and a seeded role would have pre-empted
that by handing the capability to whoever already held the role's name. Grant it per person from
Admin → Roles; `SeededRoleTest.DELIBERATELY_ADMIN_ONLY` records the decision so the gap reads as
deliberate rather than as an oversight. Note the consequence: **until it is granted, only `ROLE_ADMIN`
can set a discounting limit.**

⚠️ **The client dual-control permissions seed only on a FRESH environment.** Seeding never repairs a role
that already exists, so on a live environment `ONBOARDING_INITIATE` / `CLIENT_MAINTAIN_INITIATE` (makers),
`ONBOARDING_APPROVE` / `CLIENT_MAINTAIN_APPROVE` (checkers) and `ONBOARDING_VIEW` (watchers) arrive only
through `docs/db/client-dual-control-role-grants.sql`, which must run **in the deploy window**: the rerouted
matchers (13g–13j, 39a–39g) stop answering to `CORPORATE_USERS_MANAGE`, `CORPORATE_ACCOUNTS_MANAGE`,
`CORPORATE_DETAILS_MANAGE`, `PROFILE_ACCESS_MANAGE`, `INDIVIDUALS_MANAGE` and `APPROVAL_TIERS_MANAGE` the
moment the build starts, so until the grants run those screens answer **Access denied** to everyone but
`ROLE_ADMIN`. The script grants the maker half to every role already holding one of those manage
permissions, the checker half to **System Support Supervisor** (edit the role name to match the
environment — it must not be a role whose members also capture), and `ONBOARDING_VIEW` to Auditor, System
Support and System Support Supervisor.

⚠️ `AUDIT_EXPORT` does **not** end in `_VIEW`, so **no seeded role holds it** — not even Auditor. Only
`ROLE_ADMIN` can export the trail until someone composes a custom role granting it. That is deliberate:
reading the trail on screen and walking out with a copy of it are different decisions.

---

## Sidebar — left nav visibility

`✓` = link is rendered for this role. Every guard is `sec:authorize="hasAnyAuthority(...)"`.

| Menu entry | Path | Guard (besides `ROLE_ADMIN`) | T | TS | O | OS | IB | IBS | SS | SSS | AU |
|---|---|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| **Back Office** (section heading) | — | any of `CORPORATES_VIEW`, `INDIVIDUALS_VIEW`, `TRANSFER_INITIATE`, `TRANSFER_VIEW`, `BATCH_VIEW`, `RTGS_VIEW`, `RTGS_HOLIDAYS_VIEW`, `STP_MESSAGES_VIEW`, `ZIMRA_VIEW`, `INVOICE_DISCOUNTING_VIEW`, `TELEGRAPHIC_TRANSFER_VIEW`, `ONBOARDING_VIEW`, `ONBOARDING_APPROVE`, `CLIENT_MAINTAIN_APPROVE`, `ONBOARDING_INITIATE`, `CLIENT_MAINTAIN_INITIATE`, `WALLET_OUTCOME_PROCESS`, `ZIMRA_TAX_PAY_INITIATE`, `ZIMRA_TAX_PAY_APPROVE` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Corporates | `/back-office/clients/corporates` | `CORPORATES_VIEW` | ✓ | ✓ | ✓ | ✓ |   |   | ✓ | ✓ | ✓ |
| Client Approvals | `/back-office/onboarding/approvals` | any of `ONBOARDING_VIEW`, `ONBOARDING_APPROVE`, `CLIENT_MAINTAIN_APPROVE`, `ONBOARDING_INITIATE`, `CLIENT_MAINTAIN_INITIATE` — capturers see it too: a maker needs somewhere to see what became of their own captures |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Transfers → RTGS Transfer | `/back-office/transfer/rtgs` | `TRANSFER_INITIATE` | ✓ | ✓ | ✓ | ✓ |   |   |   |   |   |
| Transactions | `/back-office/transactions` | `TRANSFER_VIEW` (transfers) **or** `ZIMRA_TAX_PAY_INITIATE` / `ZIMRA_TAX_PAY_APPROVE` (the bank's own tax payments — per person, no seeded role). One history and one detail page (`/back-office/transactions/{id}`) for every kind in `BackOfficeTransactionKind`; each viewer is returned only their own kinds of row, and a row of another kind opens as not-found | ✓ | ✓ | ✓ | ✓ |   |   | ✓ | ✓ | ✓ |
| Unconfirmed Payments | `/back-office/transactions/wallet-outcomes` | `WALLET_OUTCOME_PROCESS` (one permission reads AND settles; also gates the dashboard's danger chip) |   |   |   | ✓ |   |   |   |   |   |
| Batch Payments | `/back-office/batch-payments` | `BATCH_VIEW` | ✓ | ✓ | ✓ | ✓ |   |   | ✓ | ✓ | ✓ |
| RTGS > Review Queue | `/back-office/transactions/rtgs` | `RTGS_VIEW` | ✓ | ✓ | ✓ | ✓ |   |   | ✓ | ✓ | ✓ |
| RTGS > Holidays | `/back-office/stp/holidays` | `RTGS_HOLIDAYS_VIEW` |   |   | ✓ | ✓ |   |   | ✓ | ✓ | ✓ |
| RTGS > STP Messages | `/back-office/stp/messages` | `STP_MESSAGES_VIEW` |   |   | ✓ | ✓ |   |   | ✓ | ✓ | ✓ |
| Telegraphic Transfers | `/back-office/transactions/telegraphic-transfer` | `TELEGRAPHIC_TRANSFER_VIEW` |   |   |   |   | ✓ | ✓ | ✓ | ✓ | ✓ |
| ZIMRA TIN Verification | `/back-office/zimra/tin-verification` | `ZIMRA_VIEW` | ✓ | ✓ |   |   |   |   | ✓ | ✓ | ✓ |
| Payments → ZIMRA Domestic Tax | `/back-office/zimra/domestic` | `ZIMRA_TAX_PAY_INITIATE` (no seeded role — per person) |   |   |   |   |   |   |   |   |   |
| Payments → ZIMRA Tax Accounts | `/back-office/zimra/registration` | `ZIMRA_TAX_PAY_INITIATE` |   |   |   |   |   |   |   |   |   |
| Exchange Rates | `/exchange-rates` | *(none — any authenticated user)* | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| **Admin** (section heading) | — | any of `USERS_VIEW`, `ROLES_VIEW`, `DEPARTMENTS_VIEW`, `SYSTEM_SETTINGS_VIEW`, `AUDIT_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Users | `/admin/users` | `USERS_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Departments | `/admin/departments` | `DEPARTMENTS_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Roles | `/admin/roles` | `ROLES_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Permissions | `/admin/permissions` | `ROLES_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| System Settings | `/admin/system-settings` | `SYSTEM_SETTINGS_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Audit Trail | `/admin/audit` | `AUDIT_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |

The client section of the sidebar (`hasRole('ROLE_CLIENT')` and, inside it,
`hasRole('ROLE_CLIENT_INITIATE_TRANSACTION')`) is a separate tree and is not part of this matrix. Some of its
entries are feature-flag or data driven rather than permission driven — Cash Requests / Service Requests need
`hasReadOnlyAccounts`, ZIPIT and Telegraphic Transfer need their runtime system settings, My Profiles needs
`hasMultipleProfiles`.

---

## In-page guards — per-corporate tabs

`corporate-client.html` renders the tab strip when a back-office user opens a corporate's profile.
**Only the Audit tab carries a `sec:authorize`** — the other tabs always render, and access is enforced
server-side by the per-tab URL rules. A user who lacks a tab's permission sees the link and gets a **403**
on clicking it.

| Tab | Server-side guard (besides `ROLE_ADMIN`) | T | TS | O | OS | IB | IBS | SS | SSS | AU |
|---|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Accounts *(also the bare corporate landing)* | `CORPORATE_ACCOUNTS_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Users | `CORPORATE_USERS_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Beneficiaries | `CORPORATE_BENEFICIARIES_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Standing Orders | `CORPORATE_STANDING_ORDERS_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Approval Tiers | `APPROVAL_TIERS_VIEW` (edits need `APPROVAL_TIERS_MANAGE`) |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Details | `CORPORATE_DETAILS_VIEW` (edits need `CORPORATE_DETAILS_MANAGE`) |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| Audit *(the only tab with a `sec:authorize`)* | `AUDIT_VIEW` |   |   |   |   |   |   | ✓ | ✓ | ✓ |

⚠️ **Teller / Teller Supervisor / Operations hold `CORPORATES_VIEW` but no per-corporate `_VIEW`.** They see
the Corporates **list** in the sidebar and can open it — but clicking through to a corporate 403s, because the
bare landing renders the Accounts tab and needs `CORPORATE_ACCOUNTS_VIEW`. That is intended (the list is what
they need to look a client up), but it is a rough edge worth knowing before someone reports it as a bug.

Client dual control adds three in-page guards and **no new tab** — the tab strip is unchanged.

| Guard | Where | Authority (besides `ROLE_ADMIN`) | T | TS | O | OS | IB | IBS | SS | SSS | AU |
|---|---|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Outstanding-change badges in the client header line ("N awaiting approval" / "not applied") | `fragments/client-change-banner.html`, included by **both** `corporate-client.html` and `individual-client.html`, so it shows on every tab | any of `ONBOARDING_VIEW`, `ONBOARDING_APPROVE`, `CLIENT_MAINTAIN_APPROVE`, `ONBOARDING_INITIATE`, `CLIENT_MAINTAIN_INITIATE` |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| **Client approvals** dashboard card | `backoffice/index.html` | the same five |   |   |   |   |   |   | ✓ | ✓ | ✓ |
| **Approve** / **Reject** buttons on a request | `backoffice/onboarding/approval-details.html` | `ONBOARDING_APPROVE` **or** `CLIENT_MAINTAIN_APPROVE` |   |   |   |   |   |   |   | ✓ |   |

A watcher (`ONBOARDING_VIEW` only) or a maker opens a request and sees no decision buttons; **Cancel
request** is revealed by the page's script to the maker who captured it. Hiding is the courtesy — rule 13h
is the control.

---

## URL guards — server-side (authoritative)

Evaluated before any template renders; a user without the authority gets a 403 even typing the URL directly.

Spring Security uses the **first matching rule**, so **order matters** and the table below is in actual
`SecurityConfig` order. Every rule allows `ROLE_ADMIN` in addition to the authority named.

| # | Method | Path pattern | Authority required |
|---|---|---|---|
| 1 | any | `/auth/**`, `/api/auth/**`, `/css/**`, `/js/**`, `/img/**`, `/svg/**`, `/vendor/**` | **Public** (no auth). `/actuator/**` is deliberately **NOT** here. |
| 2 | GET | `/admin/users/**`, `/api/admin/user/paginated` | `USERS_VIEW` |
| 3 | any | `/api/admin/user/**` | `USERS_MANAGE` |
| 4 | GET | `/admin/roles`, `/admin/permissions`, `/api/admin/role/paginated`, `/api/admin/permission/all` | `ROLES_VIEW` **or** `USERS_MANAGE` (the user form assigns roles, so it may list them) |
| 5 | any | `/api/admin/role/**` | `ROLES_MANAGE` |
| 6 | GET | `/admin/departments`, `/api/admin/department/paginated` | `DEPARTMENTS_VIEW` |
| 7 | any | `/api/admin/department/**` | `DEPARTMENTS_MANAGE` |
| 8 | GET | `/admin/system-settings`, `/api/admin/system-settings/**` | `SYSTEM_SETTINGS_VIEW` |
| 9 | any | `/api/admin/system-settings/**` | `SYSTEM_SETTINGS_MANAGE` |
| 10 | GET | `/api/admin/audit/export` | `AUDIT_EXPORT` — **must precede the audit search rule**, or an `AUDIT_VIEW` holder could walk out with the file |
| 11 | GET | `/admin/audit/**`, `/api/admin/audit/**` | `AUDIT_VIEW` |
| 12 | GET | `/back-office/transactions/rtgs/**`, `/api/back-office/transactions/rtgs/**` | `RTGS_VIEW` — must precede `/back-office/transactions` |
| 13 | any | `/api/back-office/transactions/rtgs/**` | `RTGS_APPROVE` |
| 13w | any | `/back-office/transactions/wallet-outcomes/**`, `/api/back-office/transactions/wallet-outcomes/**` | `WALLET_OUTCOME_PROCESS` — reads the queue AND settles; must precede `/back-office/transactions`. The API controller has no `@PreAuthorize`: this rule is the whole gate (pinned by `SecurityConfigCoverageTest`). The officer's attestation is enforced in the service |
| 13a | GET | `/back-office/stp/holidays`, `/api/back-office/stp/holidays/**` | `RTGS_HOLIDAYS_VIEW` |
| 13b | any | `/api/back-office/stp/holidays/**` | `RTGS_HOLIDAYS_MANAGE` — keep both **above** any future `/back-office/stp/**` catch-all |
| 13c | POST | `/api/back-office/stp/messages/*/resubmit`, `.../repair`, `.../reprocess` | each verb's own `STP_MESSAGE_*_INITIATE` — the maker halves; must precede the STP GET rule |
| 13d | POST | `/api/back-office/stp/message-actions/initiate/approval`, `.../approve`, `.../reject`, `.../resend-token`, `.../resendToken/alternateChannel` | any of `STP_MESSAGE_RESUBMIT_APPROVE` / `STP_MESSAGE_REPAIR_APPROVE` / `STP_MESSAGE_REPROCESS_APPROVE` — the checker halves share the decision endpoints; the service routes each request to ITS action's permission. The two resend-token routes issue the checker's own 2FA code, so they share the checker authorities |
| 13e | POST | `/api/back-office/stp/message-actions/*/cancel` | any of the three `STP_MESSAGE_*_INITIATE` — a maker withdrawing their own request (service enforces maker-only) |
| 13f | GET | `/api/back-office/stp/message-actions/**` | `STP_MESSAGES_VIEW` (pending-action panel, row badges, work-queue tiles) |
| 13g | POST | `/api/back-office/onboarding/client/*/user`, `.../onboarding/client/*/account` | `ONBOARDING_INITIATE` — a maker capturing a new client user or an account link. `BackOfficeOnboardingApiController` carries **no** `@PreAuthorize`: these matchers **are** the maker/checker gate, and `SecurityConfigCoverageTest` pins them as whole rule text |
| 13h | POST | `/api/back-office/onboarding/requests/initiate/approval`, `.../approve`, `.../reject`, `.../resend-token`, `.../resendToken/alternateChannel` | `ONBOARDING_APPROVE` **or** `CLIENT_MAINTAIN_APPROVE` — the queue mixes both families, so the decision endpoints take either and the service routes each request to its own action's permission (same shape as 13d). The two resend-token routes issue the checker's own 2FA code |
| 13i | POST | `/api/back-office/onboarding/requests/*/cancel` | `ONBOARDING_INITIATE` **or** `CLIENT_MAINTAIN_INITIATE` — a maker withdrawing their own capture (service enforces maker-only) |
| 13j | GET | `/back-office/onboarding/approvals`, `/back-office/onboarding/approvals/*` (the request page the approver emails link to), `/api/back-office/onboarding/requests/**` (queue, one request, header counts, per-client badges) | any of `ONBOARDING_VIEW`, `ONBOARDING_APPROVE`, `CLIENT_MAINTAIN_APPROVE`, `ONBOARDING_INITIATE`, `CLIENT_MAINTAIN_INITIATE` — capturers read it too: a maker needs to see what became of their own captures. **GET only**, and it must stay **below** 13h — a verb-less variant would hand approve and reject to anyone who can read the queue |
| 13k | GET | `/api/back-office/stp/messages/export` | `STP_MESSAGES_EXPORT` — **must precede 13l**, or an `STP_MESSAGES_VIEW` holder could walk out with the file (same split as rule 10) |
| 13l | GET | `/back-office/stp/messages`, `/back-office/stp/messages/**` (standalone message details), `/api/back-office/stp/messages/**` | `STP_MESSAGES_VIEW` — **GET only**: every mutation above carries its own explicit rule; non-GET falls through to the back-office backstop |
| 13m | GET | `/api/back-office/invoice-discounting/export` | `INVOICE_DISCOUNTING_EXPORT` — **must precede 13n**, or a viewer could walk out with client names and settlement accounts (same split as rules 10 and 13k) |
| 13n | GET | `/back-office/invoice-discounting/**` + API, `/back-office/suppliers/**` + API, `/back-office/debtors/**` + API | `INVOICE_DISCOUNTING_VIEW` — **GET only**, and wider than its name suggests: it opens the whole supplier and debtor book, not just the invoice queue |
| 13o | POST | `/api/back-office/invoice-discounting/*/approve` | `INVOICE_DISCOUNTING_APPROVE` — the bank-side decision, dual control (the reviewer may not also approve) |
| 13p | POST | `/api/back-office/invoice-discounting/*/reject` | `INVOICE_DISCOUNTING_PROCESS` **or** `INVOICE_DISCOUNTING_APPROVE` — mirrors rule 16. Dual control exists to stop one person paying money **out**, not to stop one person refusing |
| 13q | any | `/api/back-office/invoice-discounting/**` | `INVOICE_DISCOUNTING_PROCESS` (review / hold / release / retry disbursement) |
| 14 | GET | `/back-office/transactions/telegraphic-transfer/**` + API | `TELEGRAPHIC_TRANSFER_VIEW` |
| 15 | POST | `/api/back-office/transactions/telegraphic-transfer/*/approve` | `TELEGRAPHIC_TRANSFER_APPROVE` |
| 16 | POST | `/api/back-office/transactions/telegraphic-transfer/*/reject` | `TELEGRAPHIC_TRANSFER_PROCESS` **or** `TELEGRAPHIC_TRANSFER_APPROVE` |
| 17 | any | `/api/back-office/transactions/telegraphic-transfer/**` | `TELEGRAPHIC_TRANSFER_PROCESS` (process / request-info / resume / notes) |
| 18 | any | `/back-office/transfer/**` | `TRANSFER_INITIATE` |
| 18h | GET | `/back-office/transactions`, `/back-office/transactions/*` (one segment: a detail page), `/api/back-office/transactions/paginated` | The UNION of every `BackOfficeTransactionKind`'s view permissions — today `TRANSFER_VIEW` **or** `ZIMRA_TAX_PAY_INITIATE` **or** `ZIMRA_TAX_PAY_APPROVE`. Only the door: the list returns each viewer their own kinds, and the detail page answers not-found for a row of a kind the viewer may not see. Must precede rule 19 and follow the rtgs / wallet-outcomes / telegraphic-transfer rules; `SecurityConfigCoverageTest` pins the text, the order, and that the rule names exactly the kinds' union. **Adding a back-office transaction type = one `BackOfficeTransactionKind` constant, plus its view permission here** |
| 19 | GET | `/back-office/transactions/**`, `/api/back-office/transactions/**` | `TRANSFER_VIEW` — what is left after 18h: a transfer's confirmation download |
| 20 | POST | `/api/back-office/transactions/initiate`, `.../cancel` | `TRANSFER_INITIATE` |
| 21 | POST | `/api/back-office/transactions/initiate/approval`, `.../approve`, `.../reject` | `TRANSFER_APPROVE` |
| 22 | POST | `/api/back-office/transactions/resend-token`, `.../resendToken/alternateChannel` | `TRANSFER_INITIATE` **or** `TRANSFER_APPROVE` (resends serve both 2FA flows) |
| 23 | GET | `/back-office/batch-payments/**`, `/api/back-office/batch/**` | `BATCH_VIEW` |
| 24 | POST | `/api/back-office/batch`, `/api/back-office/batch/cancel` | `BATCH_INITIATE` |
| 25 | POST | `/api/back-office/batch/initiate/approval`, `.../approve`, `.../reject` | `BATCH_APPROVE` |
| 26 | POST | `/api/back-office/batch/resendToken`, `.../resendToken/alternateChannel` | `BATCH_INITIATE` **or** `BATCH_APPROVE` |
| 27 | GET | `/back-office/zimra/**` | `ZIMRA_VIEW` |
| 28 | any | `/api/back-office/utility/standing-orders/run-now` | `SYSTEM_SETTINGS_MANAGE` (QA/ops back door — also 404s unless `serviceConfig.qaStandingOrderRunNowEnabled`, which is **off** by default) |
| 29 | any | `/api/back-office/utility/**` | `ZIMRA_PROCESS` |
| 29a | POST | `/api/back-office/zimra/registration/**` | `ZIMRA_TAX_PAY_INITIATE` — the bank's own ZIMRA registration. Its own API tree, apart from the front counter's `/api/back-office/utility/**` (`ZIMRA_PROCESS`). The service re-checks the permission itself |
| 29b | POST | `/api/back-office/zimra/payments/initiate`, `/payments/cancel` | `ZIMRA_TAX_PAY_INITIATE` (re-checked in `TransactionServiceImpl.initiate` / `cancelTransaction`) |
| 29c | POST | `/api/back-office/zimra/payments/initiate/approval`, `/approve`, `/reject`, `/resend-token`, `/resendToken/alternateChannel` | `ZIMRA_TAX_PAY_APPROVE` (the engine re-checks it per action: `Action.BANK_TAX_PAYMENT`) |
| 29d | GET | `/back-office/zimra/registration`, `/back-office/zimra/domestic` | `ZIMRA_TAX_PAY_INITIATE` |
| 29e | GET | `/api/back-office/zimra/**` | `ZIMRA_TAX_PAY_INITIATE` **or** `ZIMRA_TAX_PAY_APPROVE` |
| 29f | any | `/api/back-office/zimra/**` | `ROLE_ADMIN` only — anything else under the API tree is shut instead of falling to the backstop. The API tree only: a view pattern would shut the front counter's tin-verification and customs pages. ⚠️ Rules 29a–29f sit ABOVE rule 27 in `SecurityConfig` (numbered here by feature, not position): the two pages in 29d share rule 27's prefix, and beneath it a `ZIMRA_VIEW` holder would open them. `SecurityConfigCoverageTest` pins the rule text, the order, and what a `ZIMRA_VIEW`-only user is answered for each address |
| 30 | GET | `/back-office/clients/corporates/*/transactions` | `CORPORATE_TRANSACTIONS_VIEW` |
| 31 | GET | `/back-office/clients/corporates/*/authorizations` | `CORPORATE_AUTHORIZATIONS_VIEW` |
| 32 | GET | `/back-office/clients/corporates/*/approval-tiers` | `APPROVAL_TIERS_VIEW` |
| 33 | GET | `/back-office/clients/corporates/*/users/**` | `CORPORATE_USERS_VIEW` |
| 34 | GET | `/back-office/clients/corporates/*/beneficiaries/**` | `CORPORATE_BENEFICIARIES_VIEW` |
| 35 | GET | `/back-office/clients/corporates/*/standing-orders/**` | `CORPORATE_STANDING_ORDERS_VIEW` |
| 36 | GET | `/back-office/clients/corporates/*/details` | `CORPORATE_DETAILS_VIEW` |
| 37 | — | *(retired)* `/back-office/clients/corporates/*/zimra` — the ZIMRA Registration tab is gone; clients register their own tax accounts at `/payment/zimra/registration` (client tree — `/payment/**` and `/api/client/**` already sit in the `hasRole("CLIENT")` catch-all; the page itself redirects non-initiators, individuals and feature-off clients home). `CORPORATE_ZIMRA_VIEW` is purged by `docs/db/retire-corporate-zimra-view-permission.sql` | — |
| 38 | GET | `/back-office/clients/corporates/*/accounts`, `/back-office/clients/corporates/*` | `CORPORATE_ACCOUNTS_VIEW` (the bare landing renders the accounts tab) |
| 39 | GET | `/back-office/clients/**` | `CORPORATES_VIEW` (the corporates + individuals lists) |
| 39a | PUT | `/api/back-office/client/*/approval-tiers` | `ONBOARDING_INITIATE` — **was `APPROVAL_TIERS_MANAGE`** (rule 41). Capturing and deciding must be separately grantable, so a capture never answers to the screen's old manage permission. ⚠️ With the kill switch OFF `submit()` additionally demands the operation's ORIGINAL permission (`BackOfficeOperation.legacyPermission` — here `APPROVAL_TIERS_MANAGE`), so a System Support officer holding only the capture authority is still refused, exactly as on 1.2.8 |
| 39b | POST / PUT / DELETE | `/api/back-office/client/*/user/*/profile-access`, `.../profile-access/*/permissions`, `.../profile-access/*/status`, `.../profile-access/*` | `CLIENT_MAINTAIN_INITIATE` — **was `PROFILE_ACCESS_MANAGE`** (rule 43). The read rule 42 is unchanged |
| 39c | PUT / DELETE | `/api/back-office/client/*/user/status`, `.../user/*/details`, `.../user/*/permissions`, `.../user/*/delete` | `CLIENT_MAINTAIN_INITIATE` — **was `CORPORATE_USERS_MANAGE`** (rule 45); creating a client user moved to 13g |
| 39d | PUT / POST | `/api/back-office/client/*/details`, `/api/back-office/client/status`, `/api/back-office/client/*/convert-to-individual` | `CLIENT_MAINTAIN_INITIATE` — **was `CORPORATE_DETAILS_MANAGE`** (rule 49), and `INDIVIDUALS_MANAGE` for the conversion |
| 39e | DELETE | `/api/back-office/accounts/client/*/account/*` | `CLIENT_MAINTAIN_INITIATE` — unlinking an account; **was `CORPORATE_ACCOUNTS_MANAGE`** (rule 52). Linking one is 13g |
| 39f | POST | `/api/back-office/individual` | `ONBOARDING_INITIATE` — creating an individual issues that person login credentials in the same call, so it is a capture like any other onboarding step, not individual administration |
| 39g | PUT / DELETE | `/api/back-office/individual/*/details`, `.../individual/*/status`, `.../individual/*/user/status`, `/api/back-office/individual/*` | `CLIENT_MAINTAIN_INITIATE` — **was `INDIVIDUALS_MANAGE`** |
| 40 | GET | `/api/back-office/client/*/approval-tiers/**` | `APPROVAL_TIERS_VIEW` |
| 41 | any | `/api/back-office/client/*/approval-tiers/**` | `APPROVAL_TIERS_MANAGE` — the tier save is captured by 39a, so nothing non-GET reaches this today |
| 42 | GET | `/api/back-office/client/*/user/*/profile-access`, `.../profile-access/**` | `PROFILE_ACCESS_VIEW` — must precede the generic user rules; granting a second profile is a bigger deal than editing details |
| 43 | any | `/api/back-office/client/*/user/*/profile-access`, `.../profile-access/**` | `PROFILE_ACCESS_MANAGE` — every profile-access mutation is captured by 39b, so this matches no live endpoint today |
| 44 | GET | `/api/back-office/client/*/user/**` | `CORPORATE_USERS_VIEW` |
| 45 | any | `/api/back-office/client/*/user/**` | `CORPORATE_USERS_MANAGE` — after 39c this is the password reset only, which is deliberately **not** captured |
| 46 | GET | `/api/back-office/client/*/beneficiary/**` | `CORPORATE_BENEFICIARIES_VIEW` |
| 47 | GET | `/api/back-office/client/*/standing-order/**` | `CORPORATE_STANDING_ORDERS_VIEW` |
| 47b | GET | `/api/back-office/client/*/invoice-discounting/suppliers/**` | `INVOICE_DISCOUNTING_VIEW` — the debtor's approved supplier list and the add-picker's candidates; part of the tab, so it shares the tab's authority. Precedes 47a, whose exact-path pattern would not match it anyway |
| 47c | any | `/api/back-office/client/*/invoice-discounting/suppliers/**` | `INVOICE_DISCOUNTING_LIMITS_MANAGE` — adding a supplier to, or removing one from, a debtor's list decides who may draw against that debtor: a facility-sizing decision, kept with the limits and away from the reviewer's `_PROCESS`. Pinned by `SecurityConfigCoverageTest` |
| 47a | any | `/api/back-office/client/*/invoice-discounting` | `INVOICE_DISCOUNTING_LIMITS_MANAGE` — PUT-only controller, so this gates the write and nothing else; the tab's own GET is rule 13n's sibling at `/back-office/clients/corporates/*/invoice-discounting` on `INVOICE_DISCOUNTING_VIEW`. **This one matcher IS the credit-team separation** (see role **CL**), pinned by `SecurityConfigCoverageTest` |
| 48 | GET | `/api/back-office/client/**` | `CORPORATES_VIEW` |
| 49 | any | `/api/back-office/client/**` | `CORPORATE_DETAILS_MANAGE` — details and status updates are captured by 39d, so this is now the catch-all for anything else appearing under `/api/back-office/client/**` |
| 50 | GET | `/api/back-office/accounts/*/details` | `TRANSFER_INITIATE` **or** `CORPORATE_ACCOUNTS_VIEW` **or** `ZIMRA_TAX_PAY_INITIATE` (account inquiry also serves the transfer capture form and the bank's own tax registration) |
| 51 | GET | `/api/back-office/accounts/**` | `CORPORATE_ACCOUNTS_VIEW` |
| 52 | any | `/api/back-office/accounts/**` | `CORPORATE_ACCOUNTS_MANAGE` — the unlink is captured by 39e and the link moved to 13g, so this matches no live endpoint today |
| 53 | any | `/back-office/**`, `/api/back-office/**` | **Back-office backstop** — any back-office `_VIEW` authority (built from the enum, so new domains are covered automatically). Every back-office role grants at least one, so this admits exactly the back-office population and excludes client users. |
| 54 | any | `/admin/**`, `/api/admin/**` | **Admin backstop** — a `_VIEW` from the admin-section domains only (`Back office users`, `Roles`, `Departments`, `System settings`). Deliberately **tighter** than the back-office backstop: an unmatched future `/admin` endpoint must not be reachable by, say, a Teller. |
| 55 | any | `/accounts/**`, `/batch-payments/**`, `/service-request-batches/**`, `/transactions/**`, `/transfer/**`, `/beneficiaries/**`, `/payment/**`, `/profiles/**`, `/api/client/**` | `hasRole("CLIENT")` |
| 56 | any | anything else | Authenticated |

Note that `/standing-orders/**`, `/service-requests/**` and `/exchange-rates` are **not** in rule 55 — they
fall through to rule 56 (authenticated).

---

## Quirks worth knowing

1. **Every page and API is matched to its own permission — the sidebar is not the security boundary.**
   There is no longer a permissive `/back-office/**` rule that any back-office user satisfies. The two
   backstops (rules 53/54) only catch paths that no specific rule matched, and they still demand a
   back-office (respectively admin-section) `_VIEW`. **A Teller typing `/admin/roles` gets a 403.** Hiding a
   link is a courtesy; the server rule is the control.

2. **`AUDIT_EXPORT` is held by no seeded role.** Not even Auditor — `allViews()` filters on the `_VIEW`
   suffix. Only `ROLE_ADMIN` can export the trail out of the box; grant it via a custom role if ops needs it.
   Rule 10 must stay **above** rule 11 or the distinction evaporates.

3. **`CORPORATES_VIEW` gets you the list, not a client.** Teller / Teller Supervisor / Operations can open
   the Corporates list but 403 on any individual corporate — the landing page needs `CORPORATE_ACCOUNTS_VIEW`.
   See the tab table above.

4. **Legacy `ROLE_BACK_OFFICE_*` values still exist but are checked nowhere.** They are
   `PermissionScope.LEGACY` rows kept so pre-migration `permissions` records still resolve, and so the
   startup hook (`AppConfig.migrateLegacyBackOfficeUsers`) can convert a user holding one into the seeded
   role whose `legacyBundle` matches. Grepping for them will find the enum and nothing else. **Do not add a
   new one** — new back-office capability ships as a *permission*, and ops composes it into a role at runtime.

5. **Telegraphic Transfer maker-checker is enforced separately.** The approver must differ from the
   processor — a check inside the service, not in `SecurityConfig`. Holding both
   `TELEGRAPHIC_TRANSFER_PROCESS` and `_APPROVE` does not let one person do both legs on the same transfer.

6. **The dual-control kill switch does not gate the permissions — but OFF re-imposes the old ones.**
   `service-config.onboarding-maker-checker-enabled` (default **false**, ships dark) decides only whether a
   capture queues for a second officer or applies immediately. With it OFF there is no checker, so `submit()`
   also requires the permission the screen demanded before dual control (`BackOfficeOperation.legacyPermission`,
   type-aware: an individual's record answers to `INDIVIDUALS_MANAGE`) — the grant script hands the capture
   authority to every role that held ANY of the six old manage permissions, and without this rule a single
   officer could apply every client change on day one. Rules 13g–13j and 39a–39g demand the capture
   and approve authorities **either way**, so the grant script runs at every deploy, flag on or off, and a
   maker holding only the old `*_MANAGE` permission is denied whether or not dual control is switched on.
   Maker ≠ checker is enforced in the service (as with telegraphic transfer, quirk 5), not in `SecurityConfig`.

7. **`ROLE_ADMIN` ≠ `ROLE_BACK_OFFICE_ADMIN`.** `ROLE_ADMIN` is the hardcoded break-glass authority in every
   rule. `ROLE_BACK_OFFICE_ADMIN` is a legacy bundle that nothing checks (see quirk 4) — granting it confers
   nothing.

---

## How to update this doc

1. Make the change (SecurityConfig rule, sidebar template, seeded role, or in-page guard).
2. Find the relevant row(s) above. Add or remove `✓` marks; add the rule in **its actual position** in the
   URL-guards table (order is load-bearing).
3. Bump the **Last verified** date at the top.
4. New *permission* → add it to the roles legend where a seeded role picks it up, and to the guard column of
   any sidebar/tab row it now gates. New *seeded role* → add a column to all three tables.
5. Verify in a browser as the **least-privileged** role that should reach the page — never as
   `admin.WebBanking`. `ROLE_ADMIN` bypasses every rule and will mask exactly the defect you are looking for.

---

## Quick verification checklist

If you suspect drift between this doc and the code:

```bash
# URL guards, in order. (Grepping for hasRole/ROLE_ is now almost useless —
# the only hasRole left is the client rule; everything back office is hasAnyAuthority.)
grep -n "requestMatchers\|hasAnyAuthority\|hasRole" src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java

# Sidebar guards
grep -n "sec:authorize" src/main/resources/templates/fragments/sidebar.html

# Per-corporate tab guards (expect exactly ONE hit — the Audit tab)
grep -n "sec:authorize" src/main/resources/templates/fragments/corporate-client.html

# The permission catalog and the seeded bundles
grep -n "BACK_OFFICE," src/main/java/zw/co/innbucks/online/banking/domain/enums/SystemPermission.java
grep -n "EnumSet.of\|plus(\|allViews()" src/main/java/zw/co/innbucks/online/banking/domain/enums/SeededRole.java
```
