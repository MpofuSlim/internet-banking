# Back Office Department Segregation — Deploy Runbook

Operational runbook for deploying the **back office department segregation** increment to an
environment already running the 1.1.0-line build (the one with granular back office
permissions + custom roles). Read it end-to-end first — there is **one** ordered database step
that must run *before* the new build boots, plus an *optional* historical backfill that runs
*after* departments are assigned.

## Why this needs a runbook

This project runs Hibernate `ddl-auto=update` (no Flyway/Liquibase). On startup Hibernate
**adds** new tables/columns but **never** regenerates an enum `CHECK` constraint. This feature
adds two new `SystemPermission` values (`DEPARTMENTS_VIEW`, `DEPARTMENTS_MANAGE`), which
`AppConfig.setUpPermissions()` INSERTs on every boot — so the `permissions.name` CHECK must
already allow them or **first boot fails its permission seeding**. Everything else this feature
adds is constraint-free:

- `participant_groups` table — `ddl-auto` CREATEs it (no SQL needed).
- `group_id` columns on `users`, `transactions`, `batches`, `queued_actions` — added **nullable**,
  so the ALTER succeeds against existing rows and there is **no write-failure window** (unlike the
  1.1.0 `version` backfills).

So there is exactly one hard gate (the CHECK rebuild), one optional backfill, and read-only verification.

## What's in this increment

Back office users can be assigned to a **department** (e.g. Retail, Operations, Finance). A
departmented approver may only approve work initiated within their **own** department, and their
transaction/batch lists show only their team's work. Maker-checker and 2FA still apply on top.
Admin and System Support carry **no** department and continue to see and approve everything.
Departments are runtime data, created and assigned by ops in the admin UI — there is no seed SQL
for the departments themselves.

## Deploy SQL — one script

| Script | What it does | When to run |
|--------|--------------|-------------|
| `docs/db/back-office-departments.sql` | **STEP 1** rebuilds `permissions.name` CHECK with the existing catalog **plus** `DEPARTMENTS_VIEW` / `DEPARTMENTS_MANAGE`. **STEP 3** (optional) backfills `group_id` on historical transactions/batches/queued_actions from the initiator's assigned department. **STEP 4** read-only verification. | STEP 1 **before** the new build starts; STEP 3 **after** ops assign departments; STEP 4 any time after boot |

> STEP 1 is **idempotent** and self-correcting — it looks up and drops whatever the
> Hibernate-generated constraint name actually is, then re-adds the canonical one. Safe to re-run.
> It supersedes `back-office-roles.sql` STEP 1: it rebuilds the **same** constraint with the full
> granular catalog plus the two department values. If both are run, run this one last (it is the superset).

## Procedure

### Phase 0 — Pre-flight

- [ ] Take a database backup / confirm a restore point exists.
- [ ] Confirm the artifact is the intended build (contains `Group` / `AdminDepartmentApiController`).
- [ ] (Optional) Decide the kill-switch posture: `service-config.department-segregation-enabled`
      defaults to **`true`**. Set it to `false` in config-server only if you need to deploy the code
      but keep segregation off (e.g. staged rollout) — no other config keys are required.
- [ ] Have a DBA (or yourself) ready to run SQL — **the app never runs these; a human does.**

### Phase 1 — Run STEP 1 (old build still serving)

- [ ] `back-office-departments.sql` → **STEP 1** (CHECK rebuild).

> Running it while the **old** build is up is fine — it only *widens* the constraint (adds two
> allowed values), never narrows it. It **must** be done before the new build *starts*, because
> startup permission seeding INSERTs `DEPARTMENTS_VIEW`/`_MANAGE` and would otherwise violate the
> old constraint and fail the boot.

### Phase 2 — Deploy the new build

- [ ] Stop the current instance.
- [ ] Start the new instance.
- [ ] On startup, `ddl-auto` CREATEs `participant_groups` and adds the nullable `group_id` columns
      (users / transactions / batches / queued_actions); the app then seeds the two new permissions
      and grants `DEPARTMENTS_MANAGE` to the **System Support Supervisor** seeded role
      (`DEPARTMENTS_VIEW` is granted to all read-capable roles via the all-views helper).
- [ ] Confirm the app reaches healthy/up with **no** `permissions_name_check` or `participant_groups`
      errors in the log.

### Phase 3 — Ops setup (in the app, no SQL)

- [ ] Sign in as an admin → **Admin → Departments** → create the departments (e.g. Retail,
      Operations, Finance).
- [ ] **Admin → Users** → open each back office maker/checker → set their **Department** → Save.
      Leave admin / system support with **No department** (they are cross-department by design).

> ⚠️ Until a teller/operations user is assigned a department they have **no** segregation — a
> department-less maker/checker sees and can approve every team's work (intended only for
> admin/support). Assigning departments to operational staff is what makes the control bite.

### Phase 4 — Historical backfill (optional, after Phase 3)

Run only if you want migrated users to see their **past** work in the now-department-filtered lists.
Re-runnable; only touches rows still `NULL`.

- [ ] `back-office-departments.sql` → **STEP 3** (stamps `group_id` on existing
      transactions/batches/queued_actions from each initiator's assigned department; batch child
      transactions are covered via their `initiated_by`).

### Phase 5 — Verify

Run the read-only **STEP 4** checks and confirm:

- [ ] 4.1 — `DEPARTMENTS_VIEW` and `DEPARTMENTS_MANAGE` exist in `permissions`.
- [ ] 4.2 — System Support Supervisor holds `DEPARTMENTS_MANAGE`; read-capable roles hold `DEPARTMENTS_VIEW`.
- [ ] 4.3 — departments created by ops show the expected per-department user counts.
- [ ] 4.4 — list of back office maker/checker users still **without** a department (each is
      cross-department until assigned — confirm that's intended for every name listed).
- [ ] Smoke test (live):
      - Admin → Departments: create / rename / deactivate / delete a throwaway department; duplicate-name
        and in-use-delete are rejected.
      - Maker in Dept A initiates a back office transfer; an approver in **Dept B** cannot see it in
        their list, cannot open its detail (redirected), and approving it returns
        *"You can only approve requests initiated within your department"*.
      - An approver in **Dept A** can approve it (maker-checker + 2FA still apply).
      - Admin / System Support (no department) see and can act on everything.
      - A client (corporate) login is unaffected — no department concept, lists load normally.

## Rollback

- The STEP 1 CHECK widening is backward-compatible (only *adds* allowed values), so it does **not**
  need reverting on a rollback — the old build simply never writes the new permission values.
- `participant_groups` and the nullable `group_id` columns left behind by `ddl-auto` are inert to
  the old build.
- The STEP 3 backfill only sets a nullable column the old build ignores — no revert needed.
- To disable the behaviour **without** rolling back code: set
  `service-config.department-segregation-enabled = false` (config-server) and restart — the guard
  is skipped entirely while list filtering keys off per-user department assignment.

## Notes

- **Segregation gates approval, not notification.** The approval-required email still goes to every
  holder of the back office approve permission (e.g. `TRANSFER_APPROVE`) for the participant —
  the recipient query is **not** department-filtered. So a departmented approver receives the email
  for another department's work and is only blocked when they try to approve it
  (*"You can only approve requests initiated within your department"*). Brief support: cross-department
  emails are expected; the control bites at approval time, not at notification. (Team-scoped routing
  of the notification itself is a planned follow-up.)
- **No write-failure window** for this increment (every new column is nullable; no `@Version`/CHECK
  backfill of existing rows is required) — contrast the 1.1.0 `version` backfills.
- RTGS review is **not** department-scoped (the maker is the client), and the TT/IDC review
  subsystems are out of scope for v1.
- Departments are referenced by UUID, never by name — names are freely renameable (unique per
  participant, case-insensitive).
