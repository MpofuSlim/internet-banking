# Role × Access Matrix — Back Office

What each back-office role can see and reach. Use this as the single reference when reviewing RBAC.

**Last verified:** 2026-06-24 (Telegraphic Transfer / International Banking roles added after the develop merge)

> **Note (2026-07-07):** the Invoice Discounting rows and the Credit Officer (C) / Credit
> Supervisor (CS) columns describe `feature/invoice-discounting`, which ships separately — those
> roles, permissions and pages are NOT in this build (the develop merge stripped the IDC
> carry-over). They are kept here so the matrix doesn't need re-deriving when IDC lands.

---

## Sources of truth

When any of these change, the matrix below needs to be re-checked:

| Layer | File | What it controls |
|---|---|---|
| **URL guards** (server-side, 403 if denied) | `src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java` | Hard access control. Authoritative. |
| **Sidebar visibility** | `src/main/resources/templates/fragments/sidebar.html` | What appears in the left nav. |
| **In-page guards** | `src/main/resources/templates/fragments/corporate-client.html` (per-corporate tabs) and individual page templates | Buttons / tabs / sections inside a page. |
| **Role definitions** | `src/main/java/zw/co/innbucks/online/banking/domain/enums/SystemPermission.java` | The full set of `ROLE_*` values that exist. |
| **Role assignment** | `src/main/java/zw/co/innbucks/online/banking/service/impl/UserService.java` (`assignUserRole`) | How a user's `userPermissions` strings map to `SystemPermission` enum values at creation. |

---

## Roles

Short codes used in the tables below.

| Code | Permission name | Notes |
|---|---|---|
| **SA** | `ROLE_ADMIN` | Super Admin. Currently held only by `admin.WebBanking`. Distinct from `ROLE_BACK_OFFICE_ADMIN`. |
| **SS** | `ROLE_BACK_OFFICE_SYSTEM_SUPPORT` | |
| **SSS** | `ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR` | |
| **T** | `ROLE_BACK_OFFICE_TELLER` | |
| **TS** | `ROLE_BACK_OFFICE_TELLER_SUPERVISOR` | |
| **O** | `ROLE_BACK_OFFICE_OPERATIONS_OFFICER` | |
| **OS** | `ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR` | |
| **C** | `ROLE_BACK_OFFICE_CREDIT_OFFICER` | Held by `malcom.InnBucks`. |
| **CS** | `ROLE_BACK_OFFICE_CREDIT_SUPERVISOR` | Held by `beatrice.InnBucks`. |
| **IB** | seeded role *International Banking Officer* → authorities `TELEGRAPHIC_TRANSFER_VIEW`, `TELEGRAPHIC_TRANSFER_PROCESS` | Granular (no legacy `ROLE_` bundle). Telegraphic transfers only. |
| **IBS** | seeded role *International Banking Supervisor* → IB Officer authorities **+** `TELEGRAPHIC_TRANSFER_APPROVE` | Granular (no legacy `ROLE_` bundle). |

Every back-office user *also* implicitly has the base **`ROLE_BACK_OFFICE`** — assigned automatically by `UserService.assignUserRole` for users on a `BACK_OFFICE` participant. It's not user-visible in `/user/profile` (filtered out by `PermissionServiceImpl.getUserRoleMatrix`) but matters because the `/back-office/**` URL guard accepts it. Granting `BACK_OFFICE_ADMIN` via the user creation dropdown does **not** make someone Super Admin.

---

## Sidebar — left nav visibility

`✓` = link is rendered for this role.

| Menu entry | Path | SA | SS | SSS | T | TS | O | OS | C | CS | IB | IBS |
|---|---|:-:|:-:|:-:|::|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| **Back Office** (section heading) | — | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Corporates | `/back-office/clients/corporates` | ✓ | ✓ | ✓ |  |   |   |   | ✓ | ✓ |   |   |
| Transfers → RTGS Transfer | `/back-office/transfer/rtgs` | ✓ |   |   | ✓ |   | ✓ |   |   |   |   |   |
| Transactions | `/back-office/transactions` | ✓ |   |   | ✓ | ✓ | ✓ | ✓ |   |   |   |   |
| Batch Payments | `/back-office/batch-payments` | ✓ |   |   | ✓ | ✓ | ✓ | ✓ |   |   |   |   |
| RTGS Transactions | `/back-office/transactions/rtgs` | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |   |   |   |   |
| Telegraphic Transfers | `/back-office/transactions/telegraphic-transfer` | ✓ |   |   |   |   |   |   |   |   | ✓ | ✓ |
| ZIMRA TIN Verification | `/back-office/zimra/tin-verification` | ✓ | ✓ | ✓ | ✓ | ✓ |   |   |   |   |   |   |
| Invoice Discounting → Suppliers / Debtors / Invoices | `/back-office/{suppliers,debtors,invoice-discounting}` | ✓ | ✓ | ✓ |   |   |   |   | ✓ | ✓ |   |   |
| **Admin** (section heading) | — | ✓ | ✓ | ✓ |  |   |   |   |   |   |   |   |
| Users | `/admin/users` | ✓ | ✓ | ✓ |  |   |   |   |   |   |   |   |
| Roles | `/admin/roles` | ✓ | ✓ | ✓ |  |   |   |   |   |   |   |   |
| Audit | `/admin/audit` | ✓ | ✓ | ✓ |  |   |   |   |   |   |   |   |
| System Settings | `/admin/system-settings` | ✓ | ✓ | ✓ |  |   |   |   |   |   |   |   |

---

## In-page guards — per-corporate tabs

`corporate-client.html` renders the tab strip when a back-office user opens a corporate's profile. All tabs render for every BO user *except* the IDC tab.

| Tab | SA | SS | SSS | T | TS | O | OS | C | CS | IB | IBS |
|---|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|:-:|
| Accounts | ✓ | ✓ | ✓ |   |   |   |   |   |   |   |   |
| Users | ✓ | ✓ | ✓ |   |   |   |   |   |   |   |   |
| Beneficiaries | ✓ | ✓ | ✓ |   |   |   |   |   |   |   |   |
| Standing Orders | ✓ | ✓ | ✓ |   |   |   |   |   |   |   |   |
| **Invoice Discounting** (toggle supplier/debtor + facility limits) | ✓ |   |   |   |   |   |   | ✓ | ✓ |   |   |
| ZIMRA Registration | ✓ | ✓ | ✓ |   |   |   |   |   |   |   |   |
| Details | ✓ | ✓ | ✓ |   |   |   |   |   |   |   |   |

International Banking (IB/IBS) roles have no per-corporate access — they can't reach a corporate profile (URL guard #4 excludes them), so every tab is unavailable.

---

## URL guards — server-side (authoritative)

These are evaluated before any template renders. A user without an allowed role gets a 403 even if they type the URL directly.

Order matters — Spring Security evaluates request matchers top-to-bottom and uses the first match. The most specific rules are listed first.

| Order | Path pattern | Allowed roles |
| ----- | ------------ | ------------- |
| 1 | `/auth/**`, `/api/auth/**`, `/actuator/**`, `/css/**`, `/js/**`, `/img/**`, `/svg/**`, `/vendor/**` | Public (no auth) |
| 2 | `/back-office/clients/corporates/*/invoice-discounting` + `/api/back-office/client/*/invoice-discounting` | **SA, C, CS only** |
| 3 | `/back-office/clients/corporates/*/{accounts,users,beneficiaries,standing-orders,zimra,details}/**` | SA, SS, SSS |
| 4 | `/back-office/clients/corporates`, `/back-office/clients/corporates/*` (list + bare landing) | SA, SS, SSS, C, CS |
| 5 | `/back-office/transactions/rtgs/**` + API | SA, T, TS, O, OS, SS, SSS |
| 5.1 | `GET /back-office/transactions/telegraphic-transfer/**` + API GET | SA, IB, IBS — `TELEGRAPHIC_TRANSFER_VIEW` |
| 5.2 | `POST /api/back-office/transactions/telegraphic-transfer/*/approve` | SA, IBS — `TELEGRAPHIC_TRANSFER_APPROVE` |
| 5.3 | `POST /api/back-office/transactions/telegraphic-transfer/*/reject` | SA, IB, IBS — `TELEGRAPHIC_TRANSFER_PROCESS` or `_APPROVE` |
| 5.4 | other `/api/back-office/transactions/telegraphic-transfer/**` | SA, IB, IBS — `TELEGRAPHIC_TRANSFER_PROCESS` |
| 6 | `/back-office/transactions/**` + API (non-RTGS) | SA, T, TS, O, OS |
| 7 | `/back-office/batch-payments/**` + API | SA, T, TS, O, OS |
| 8 | `/back-office/zimra/**` + API | SA, T, TS, SS, SSS |
| 9 | `/back-office/suppliers/**`, `/debtors/**`, `/invoice-discounting/**` + API | SA, SS, SSS, C, CS |
| 10 | `/back-office/transfer/**` + API | SA, T, O |
| 11 | `/back-office/**` + `/api/back-office/**` (fallback for unenumerated paths) | SA, **any BO user**, SS, SSS |
| 12 | `/admin/**` + `/api/admin/**` | SA, SS, SSS |
| 13 | `/accounts/**`, `/batch-payments/**`, `/transactions/**`, `/transfer/**`, `/beneficiaries/**`, `/payment/**`, `/invoice-discounting/**`, `/api/client/**` | CLIENT only |
| 14 | Anything else | Authenticated |

---

## Quirks worth knowing

1. **URL guards are more permissive than the sidebar.** `/back-office/**` only requires the base `BACK_OFFICE` role, so any BO sub-role can hit *any* `/back-office/*` URL by typing it directly. The sidebar is what hides links from sub-roles. Effective hard restrictions come from the more specific path rules (`/rtgs/**`, `/invoice-discounting`).

2. **Invoice Discounting is Credit + System Support only.** The sidebar menu (Suppliers / Debtors / Invoices) is restricted to Super Admin + System Support(s) + Credit Officer + Credit Supervisor. The per-corporate IDC tab inside a corporate is tighter still — Credit-only (no System Support there). Tellers and Operations may need menu visibility once Phase 6 disbursement is built and they begin processing approved invoices — re-open the sidebar guard at that point.

3. **"Admin" is ambiguous.** The user-creation dropdown has a `BACK_OFFICE_ADMIN` option (different from `ROLE_ADMIN`). The Spring `hasRole("ADMIN")` check in `SecurityConfig` matches `ROLE_ADMIN`, which is currently held only by `admin.WebBanking`. Granting `BACK_OFFICE_ADMIN` via the dropdown does **not** give Super Admin powers.

4. **Sidebar `sec:authorize` expressions list explicit role names with the `ROLE_` prefix** (e.g. `hasAnyRole('ROLE_ADMIN', 'ROLE_BACK_OFFICE_CREDIT_OFFICER')`). The `SecurityConfig` URL guards use the short form without `ROLE_` (e.g. `hasAnyRole("ADMIN", "BACK_OFFICE_CREDIT_OFFICER")`). Both refer to the same `ROLE_*` permission names — Spring strips/adds the prefix automatically. Don't be misled into thinking they're different.

5. **Telegraphic Transfer is gated by granular *permissions*, not role bundles.** Its sidebar entry and URL guards check authorities `TELEGRAPHIC_TRANSFER_VIEW` / `_PROCESS` / `_APPROVE` directly (`hasAnyAuthority(...)`), not a `ROLE_BACK_OFFICE_*` name. The seeded **International Banking Officer** (VIEW + PROCESS) and **International Banking Supervisor** (+ APPROVE) roles bundle those permissions, but any custom role granting them gets the same access — so reason about TT access by permission, not by the IB/IBS columns alone. Maker-checker is enforced separately (the approver must differ from the processor). The retired pre-granular `ROLE_BACK_OFFICE_TT_*` bundles never reached production and their purge script has been deleted (see the 1.1.6 runbook); `EnumCheckConstraintReconciler` rebuilds `permissions.name` from the enum at every boot, so the dead values simply never appear.

---

## How to update this doc

1. Make the change (sidebar template, security config, or in-page guard).
2. Find the relevant row(s) in the table above. Add or remove `✓` marks.
3. Bump the **Last verified** date at the top.
4. If a new role is introduced (e.g. a `BACK_OFFICE_AUDITOR`), add a column to all three tables and a row to the roles legend.
5. If a new menu entry is added, add a row to the sidebar table.
6. If a new URL guard is added in `SecurityConfig`, add a row to the URL-guards table.
7. Verify in a browser as a non-Admin role (e.g. log in as `malcom.InnBucks` for Credit Officer) — `admin.WebBanking` will mask sidebar visibility issues because Super Admin sees everything.

---

## Quick verification checklist

If you suspect drift between this doc and the code:

```bash
# Confirm sidebar role guards
grep -n "sec:authorize" src/main/resources/templates/fragments/sidebar.html

# Confirm URL guards
grep -n "hasAnyRole\|hasRole" src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java

# Confirm per-corporate tab guards
grep -n "sec:authorize" src/main/resources/templates/fragments/corporate-client.html

# Confirm the enum of all possible roles
grep -n "ROLE_" src/main/java/zw/co/innbucks/online/banking/domain/enums/SystemPermission.java
```
