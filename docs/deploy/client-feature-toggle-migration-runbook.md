# Client Feature Toggle Migration — Deploy Runbook

Retires the standalone `SystemSetting` feature flags (`ZIPIT_ENABLED`,
`TELEGRAPHIC_TRANSFER_ENABLED`, `MULTI_PROFILE_ACCESS_ENABLED`) and moves their gating onto the
per-client-type **Client Features** matrix (`ClientFeature` / `ClientFeatureService`). `AUDIT_ENABLED`
stays a system setting — it is a pipeline kill switch, not a client feature.

## ⚠️ Pre-flight — capture the current flag values FIRST

The migration **deletes** the three flag rows. Record what they were before deploying, or you will not know
what to switch on afterwards (and cannot roll back faithfully). Run against the online-banking database and
keep the output with the deploy record:

```sql
SELECT setting_key, enabled FROM system_settings
WHERE setting_key IN ('ZIPIT_ENABLED', 'TELEGRAPHIC_TRANSFER_ENABLED', 'MULTI_PROFILE_ACCESS_ENABLED');
```

A key that returns **no row** was already off — a missing row reads as OFF, so absent and disabled behave
identically.

## No deploy SQL

There is **nothing to run by hand.** A one-time boot migration (`ClientFeatureService.retireLegacyFeatureFlags`,
invoked from `AppConfig.seedInitialData` after the feature seed) does all of it, idempotently:

- Deletes the three retired `system_settings` rows if present.
- Deletes the orphaned `client_feature_settings` rows for the old `UTILITY_PAYMENTS` feature (it was
  split into `AIRTIME` + `ZIMRA_CUSTOMS_DUTY` + `ZIMRA_DOMESTIC_TAX`).
- Forces the existing `TELEGRAPHIC_TRANSFER` type cells OFF **once** (guarded on the old flag row still
  being present), so a feature that shipped dark does not go live for corporates the moment its global
  flag is removed. Runs only on the migrating boot — a later operator toggle is never clobbered.

New enum values need no CHECK-constraint SQL (`EnumCheckConstraintReconciler` rebuilds it on boot) and no
`@ColumnDefault` change (`ClientFeatureSetting.enabled` already has one).

## ⚠️ Features ship OFF — enable what this environment needs

Migrated features **start switched OFF for everyone.** This is deliberate: nothing turns a money rail on
across all clients on deploy. After the app is up, an admin sets what this environment should have on
**Admin → Client Features** (changes are live, no restart):

| Feature | Corporate | Individual | Set it to what the environment had before |
|---|---|---|---|
| ZIPIT transfers | off → set | off → set | whatever `ZIPIT_ENABLED` was, per the client types you want |
| Telegraphic transfers | off → **on** (its live audience) | off | on for corporates once International Banking is ready; individuals no |
| Multi-profile access | off → set | off → set | on for the client types that had `MULTI_PROFILE_ACCESS_ENABLED` |

Airtime, ZIMRA customs duty (both types) and ZIMRA domestic tax (corporates only) are seeded ON and need
no action — they preserve the previous combined "utility payments" behaviour, minus domestic tax for
individuals, which is a company payment.

The everyday rails — RTGS, internal transfers, own-account transfers, wallet transfers and beneficiaries —
are also seeded ON and need no action. They appear on the screen because they are now **kill switches**:
ops can withdraw a misbehaving rail from a client type, or from one client, without a deploy. Switching one
off hides it from the nav **and** refuses it server-side, including inside batches and standing orders.

Per-client exceptions (e.g. grant ZIPIT to one individual client, or telegraphic to one company) are set
on that client's **Details → Feature exceptions** card.

## Verify

- **Admin → Client Features** lists all 15: batch payments, service requests, cash-request batches,
  telegraphic transfers, ZIPIT, RTGS, internal transfers, own-account transfers, wallet transfers,
  standing orders, airtime, ZIMRA customs duty, ZIMRA domestic tax, beneficiaries, multi-profile access.
- **Admin → System Settings** no longer lists ZIPIT / telegraphic / multi-profile flags (only `AUDIT_ENABLED`
  and the config blobs remain).
- Boot log shows `Retired legacy feature flags: removed N SystemSetting row(s) …` on the first boot only.

## Rollback

**Reverting a feature, no redeploy:** switch it off (or back on) on **Admin → Client Features**. That is
the normal lever and needs nothing else.

⚠️ **Reverting the CODE is not symmetric — the migration is destructive.** It **deletes** the three
`system_settings` rows, and nothing in the older code re-creates them: those rows were only ever created by
hand-run deploy SQL (`docs/db/zipit-enabled-setting.sql`,
`docs/db/telegraphic-transfer-enabled-setting.sql`, `docs/db/multi-profile-access.sql`). Because
`isFeatureEnabled` treats a **missing row as OFF**, rolling back to a build that reads those keys leaves
ZIPIT, telegraphic transfers and multi-profile access **silently dark** — and there is no row on the System
Settings screen to switch back on.

**So a code rollback MUST re-seed them first**, before or with the older build. Re-run the original seed
scripts — they are idempotent and insert the rows **disabled**:

```
docs/db/zipit-enabled-setting.sql
docs/db/telegraphic-transfer-enabled-setting.sql
docs/db/multi-profile-access.sql
```

Then set each row back to what this environment actually ran with — which is why the pre-flight capture
above matters, since the migration removes the evidence:

```sql
UPDATE system_settings SET enabled = true, updated = now()
WHERE setting_key IN ('ZIPIT_ENABLED', 'TELEGRAPHIC_TRANSFER_ENABLED', 'MULTI_PROFILE_ACCESS_ENABLED')
  AND setting_key IN (/* only the keys the capture showed as enabled */);

-- Verify:
SELECT setting_key, enabled FROM system_settings
WHERE setting_key IN ('ZIPIT_ENABLED', 'TELEGRAPHIC_TRANSFER_ENABLED', 'MULTI_PROFILE_ACCESS_ENABLED');
```

The `client_feature_settings` rows are left in place by a rollback and are simply ignored by the older
code, so rolling forward again is clean.
