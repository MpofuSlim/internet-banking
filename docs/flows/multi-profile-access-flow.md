# Multi-Profile Access (Company Switching)

One login, several companies. A user signs for the parent and its subsidiaries without a separate profile
per entity — while **each company keeps its own mandate, approval limits and maker-checker rules**.

Source: CR-04. Gate: **`ClientFeature.MULTI_PROFILE_ACCESS`** on the client feature matrix, resolved on the
user's **home** company type (absent cell → OFF). Ships seeded OFF for both types.

> **Not "super user".** A linked user holds **no elevated privilege** — they hold whatever mandate each
> company grants them, which may be view-only. `ROLE_ADMIN` is the actual super administrator; do not
> conflate the two.

---

## The model in one sentence

Additional company memberships live in `user_profile_access` with **per-link permissions**; the
`AuthenticatedUser` principal remains the single source of the **active** company; "switching" re-issues the
principal for the target company **inside the same session**; everything downstream — account scoping, the
approval engine, per-company `authType`, tiered limits, department segregation, audit capture — already
reads the principal and needs no change.

```
users (UNCHANGED)                     user_profile_access (NEW)
  participant_id = HOME company         user_id · participant_id · active · linked_by
  permissions    = HOME mandate         permissions = the mandate AT THAT company
        │                                       │
        └───────────────┬───────────────────────┘
                        ▼
        AuthenticatedUser  { participantId = ACTIVE, homeParticipantId = HOME,
                             authorities  = the ACTIVE company's mandate }

Login  → principal built for HOME, from users.permissions        (byte-identical to before)
Switch → validate ACTIVE link → rebuild principal from the LINK's permissions → audit
```

**Why existing users are untouched:** the home membership never moves off the `users` row. No migration, and
a user with no links takes a login path identical to today's.

---

## Mandates are per company, never unioned

Authorities are rebuilt **from the target company's permission set alone**. They are *not* merged with the
home mandate. A signatory at the parent who holds a view-only link at a subsidiary gets **view-only
authorities** the moment they switch — initiate buttons vanish and the initiation API refuses them.

Because `WebUtil.hasPermission(...)`, the `SecurityConfig` URL rules and template `sec:authorize` blocks all
read the principal's authorities, this is automatic. No new permission plumbing exists, by design.

A client mandate is a set of **`Permission`s** (`ROLE_CLIENT` + `ROLE_CLIENT_*`), resolved from the five
capability suffixes the back office ticks — the *same* model as a user's own permissions, sharing
`PermissionService.resolveClientPermissions(...)` so the two cannot drift. **`Role` is a back-office-only
construct and never appears on a link.**

---

## Switching

`POST /api/client/profiles/switch  {participantId}` → `ProfileSwitchServiceImpl.switchProfile`

1. Feature flag on, else DENIED.
2. Re-read the **user** from the database — the principal was built when the session began and knows nothing
   of links granted or revoked since.
3. **The re-read user must still be active.** A session can outlive the account behind it; deactivating
   someone must not leave them switching between profiles until they happen to log out.
4. Target participant must exist and be **active**.
5. **The gate:** home is always allowed; anything else demands an **ACTIVE link, read fresh on every call**.
   A suspended link stops here, and so does a `participantId` the caller simply invented.
6. Rebuild the principal (`UserService.buildPrincipal`) with the target company and **that link's**
   permissions, and install it with `SecurityContextHolder.getContext().setAuthentication(...)`.
7. Audit `PROFILE_SWITCHED`.

**No re-authentication.** Login already proved identity (password + 2FA); a switch is an *authorisation*
question, and it re-validates server-side on every call rather than re-challenging the human. The session is
untouched, so the `multiFactorAuthenticated` attribute survives and 2FA is not re-prompted.

> ⚠️ **Load-bearing:** the switch **mutates the existing `SecurityContext`** rather than calling
> `SecurityContextHolder.setContext(new SecurityContextImpl(...))`. Under Spring Security 6 the context handed
> out by `getContext()` **is** the instance the session holds, so mutating it writes through; a *replacement*
> context is never saved and the switch would silently no-op on the next request. This mirrors the codebase's
> only other in-place principal swap, `UserService.acceptTerms`. Do not "tidy" it.

---

## Approver discovery — the silent-failure guard

Every approval notification funnels through two `UserRepository` queries. Both now answer *"who can exercise
this permission **at** this company?"* as:

> `users.participant_id = X` **∪** users holding an **ACTIVE, live** `user_profile_access` row for X whose
> **link permissions** carry the permission.

Miss the second arm and the feature fails in the worst possible way: it *appears* to work — the linked
approver can switch in and approve — but is **never told there is anything to approve**, so the subsidiary's
payments quietly sit. Nothing surfaces that as an error. Pinned down by
`UserRepositoryProfileAccessUnionTest` (native found, linked found, suspended **not** found, soft-deleted
**not** found, view-only link **not** notified to approve, no duplicate rows).

Linked users carry no `groupId` (departments are a back-office construct), so they fall into the department
query's existing `groupId IS NULL` arm — correct: no department can exclude someone who is in none.

### Notifying is not enough — they must also be ABLE to approve

Approver discovery was the first union. It is not the only one that matters, and shipping it alone produced a
trap: **notified, then refused.**

At a `TIERED` client, an approval is eligible only if the approver is a **member of an `ApprovalTier`**
(`AuthorizationServiceImpl` → `isEligibleApprover` → `authorityLevelOf` → tier membership). Tier members are
resolved from the back-office user list — which listed only the participant's *own* users. So a user reaching
the client through profile access could not be added to a tier, held no authority level, and had every
approval refused with *"This request needs approvers with a higher approval level"* — while the union above
dutifully emailed them about it.

So **"who can act at this profile"** is unioned too:

| Read | Query |
|---|---|
| back-office user list / tier member picker | `findProfileMembers`, `searchProfileMembers` |
| user count beside a corporate | `countProfileMembers` |
| tier membership resolution (`ApprovalTierServiceImpl.resolveMembers`) | `findProfileMember` |

A tier member means *"someone who may approve here"*, and since multi-profile access that set is a **superset**
of the participant's own users. The back-office list badges the newcomers **"Granted access"** so an operator
can tell why someone they never onboarded is listed.

⚠️ `findAllByParticipantId` is deliberately left **native-only**: duplicate detection asks *"who is already a
user AT the target profile"*, and a profile-access holder is the person being linked, not a duplicate of them.

**The rule:** if a read answers *"who can act at this participant"*, it must union active profile access. If it
answers *"whose record names this participant"*, it must not.

---

## Back office: activating it on an existing profile

Corporate user detail page → **Profile Access** card.
`/api/back-office/client/{clientId}/user/{userId}/profile-access` — gated on `PROFILE_ACCESS_VIEW` (reads)
and `PROFILE_ACCESS_MANAGE` (writes), *before* the generic `/user/**` rules in `SecurityConfig`.

- **Grant** — pick any **active** participant (corporate **or individual** — never filtered to corporate) that
  is not the user's home company and not already linked, then tick the mandate for that company.
- **Duplicate warning** — users at the target company sharing this user's email or mobile are surfaced as a
  warning. That is almost always the separate per-company login this feature retires. **Nothing is
  auto-merged** — two profiles sharing an email may still be two different mandates. Link, then retire the
  duplicate by hand.
- **Suspend / restore** — access is withdrawn without destroying the record that it existed.
- **Remove** — soft delete. The audit trail keeps the record; the same company can be linked again later.

Back office **staff cannot be linked**, and a back office participant can never be a target: a link is a
client mandate, and handing one to staff would hand them a client session.

---

## My Profiles

`GET /profiles` — one card per profile: the mandate held there, the account count, and the **open-approvals
count** that says where the work is. Rendered **entirely server-side** from
`UserProfileAccessService.getProfileOverview(userId)`; there is no per-card fetch, because there is nothing
slow to fetch.

**A user with fewer than two profiles is redirected to the dashboard.** This page exists to compare profiles
and move between them; a single card would tell them only what they already know.

**The pending count appears ONLY where the user can actually approve** (`canApprove`), and is not even queried
otherwise: telling someone how much work is waiting where they hold no authority is noise, and it discloses a
company's activity level to a view-only user.

**No balances.** They were built and then removed. Two reasons, in order of importance:
1. A balance is a core-banking call *per account*, and `getAccountBalance` is itself `@Transactional`. When it
   failed, it marked the **shared** transaction rollback-only; the per-account `try/catch` swallowed the
   exception but the enclosing transaction was already doomed, so the commit died with
   `UnexpectedRollbackException` and **the whole page 500'd** — precisely the "one bad account must not blank
   the company" failure the catch existed to prevent. Mocked unit tests cannot see this (no real transaction),
   so it only surfaced in live QA.
2. The page does not need them. It answers "where is my work", not "what is my balance" — the accounts page
   already answers that, for the company you are actually in.

The open-approvals count is stated as an **exclusion** of terminal statuses (`APPROVED`, `REJECTED`,
`CANCELLED`, `EXPIRED`) rather than a list of open ones, so a future intermediate status stays counted
instead of vanishing from every badge unnoticed.

**There is no cross-company read endpoint.** The overview is derived from the caller's own links; no
`participantId` is ever accepted from the client, so there is no IDOR surface to defend. (An earlier design
had a per-company summary endpoint that re-validated the link on every call; deleting it removed the
attack surface rather than guarding it.)

---

## What users see it called

**"Profile", not "company"** — a link may target an INDIVIDUAL participant (a business owner's personal
profile), so "company" would be wrong for those. Banks that mix a personal and a business identity behind one
login (Lloyds, NatWest, Chase) all say *profile*; "entity" is bank jargon and collides with JPA entities,
"organisation" is wrong for a person, and "account" already means a bank account here.

The switcher says **Switch profile**; the page is **My Profiles**; the user's default profile is badged
**Default** (not "Home"). The user's own login details page was renamed **My Details** to clear the collision
with "My Profiles".

⚠️ **The code still says company/participant** (`ProfileAccessDto`, `PROFILE_SWITCHED`,
`UserProfileAccess`). That divergence is deliberate — renaming the enum values would churn the audit trail
for no functional gain — but keep it in mind when writing user-facing copy: **never** put the word
"company" in front of a user.

---

## The kill switch, precisely

`ClientFeature.MULTI_PROFILE_ACCESS` OFF for the user's home company type (verified live):

- the topbar switcher disappears — a single-profile user's topbar is **byte-identical** to before the feature
- "My Profiles" leaves the sidebar, and `/profiles` redirects to the dashboard
- `POST /api/client/profiles/switch` refuses: *"Multi-profile access is not enabled"*
- every back-office mutator (link / change access / suspend / restore / remove) refuses
- the back-office Profile Access card is not rendered at all (server-side `th:if`)
- **links persist, dormant** — nothing is deleted, so switching the flag back on restores them intact

**One deliberate deviation from the plan:** the back-office *read* (`GET …/profile-access`) still answers with
the flag off. It is permission-gated (`PROFILE_ACCESS_VIEW`), the card that calls it is not rendered, and
being able to see who holds dormant access is exactly what an operator needs when deciding whether to switch
the feature back on. Nothing can be *changed* while it is off; that is what the kill switch is for.

---

## Known limits (v1)

- Cross-profile consolidated statements/exports are **out of scope** (a session is still exactly one active
  profile at a time for all transactional behaviour).
- Profile access carries permissions only — no per-access direct extras.
- Client-side self-service granting does not exist; back office only.
- Maker-checker on the mutators arrives with CR-03. Each one is already a discrete, audited service method
  taking a simple payload, so CR-03 wraps them as they stand.

---

## Revocation takes effect immediately (not at logout)

> **This section outgrew multi-profile access.** The guard below now applies to EVERY authenticated session,
> not only switched ones — because the same defect was already sitting in the app for ordinary users.

`SessionValidityInterceptor` re-validates **every authenticated request** against the database. Session
authentication builds the principal ONCE, at login, and never looks again — so without it, every revocation
is only a promise that comes true whenever the person happens to log out. They could sit on a stale mandate
all day.

It is **one indexed primary-key read**. The user's `permissions` and `roles` are `EAGER`, so their current
mandate arrives on that same read — re-deriving it is free. Beside the several queries
`ClientControllerAdvice` already runs on every client page, this is noise.

The response is graduated, because these are not the same event:

| What changed | What happens | Why |
|---|---|---|
| Account **deactivated or deleted** | Session **ends** (`/auth/login?expired=account`) | It is the emergency stop. An emergency stop must stop things. A soft-deleted user reads as absent (`@Where(deleted is null)`), so deletion and deactivation collapse to the same answer. |
| **Mandate changed** (permission/role granted or revoked) | Principal **quietly re-issued** with the current authorities | They stay signed in and keep working; they simply now hold exactly what they are supposed to hold. Revoking `APPROVE_TRANSACTION` bites on the **next request**, not at next sign-in. |
| **Profile access withdrawn** while switched into it | Returned to their **own** profile | Somewhere they are always entitled to be. With the feature off there is no switcher left to get home with, so leaving them there would strand them. |

Authorities are compared as a **set of names** — the derivation order is not meaningful, and comparing lists
would re-issue the principal on every request for nothing.

The refresh preserves the no-privilege-bleed invariant: for a switched-in session the expected mandate is the
**profile access row's permissions alone**, never the home mandate.

⚠️ This **changed an app-wide promise**. The admin screen used to say *"Changes take effect the next time the
user signs in"*; it now says they take effect straight away, because they do. That copy was updated with the
behaviour — a UI that lies about when a revocation lands is worse than one that never promised anything.

---

## Deploy

`docs/db/multi-profile-access.sql` — **STEP 1 (the `permissions.name` CHECK constraint) must run BEFORE the
new build starts**, or startup cannot seed the two new permissions. STEP 2 grants them to existing roles:
boot-time role seeding is `postIfNotFound` and deliberately never updates an existing role, so a live
environment gains nothing without it. Then the flag stays **off** until Business Banking says go.
