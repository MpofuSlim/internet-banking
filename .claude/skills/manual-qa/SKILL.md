---
name: manual-qa
description: Build/run commands and the manual QA / smoke-testing paved path for online-banking — drive scenarios through the UI with Playwright, where the local stack comes from, the app URL and QA credentials, and how to read a 2FA OTP from the dev log. Use when validating a change against the running app, doing feature sign-off, or running a release smoke test.
---

# QA and smoke testing — online-banking

## Build / run commands

```bash
# Build without tests
mvn clean package -DskipTests

# Run tests
mvn test

# Run specific test class
mvn test -Dtest=TransactionServiceTest

# Start application (requires config-server)
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

## Manual QA / smoke testing (paved path)

When validating a change against the running app (feature sign-off, bug-fix confirmation, release smoke):

- **Drive every smoke/QA scenario through the UI** with the Playwright browser tools — real login, real clicks, real forms — not raw API/fetch calls. The point is to prove the user-facing flow, including the JS layer, templates, and server gate together. Reach for a direct API call only when a scenario genuinely can't be produced through the UI (e.g. forcing a negative-auth POST a hidden button won't emit), and say so.
- **Review the UI/UX of every touched page with the `frontend-design` skill** — as the quality/legibility lens (hierarchy, spacing, contrast, button legibility, humanised labels, dates `DD MMM YYYY HH:mm`, focus/aria, empty/error states), NOT a licence to introduce a new aesthetic. House style wins; model from the closest canonical page.
- The user starts the local stack (config-server / discovery / online-banking) from the IDE — do NOT drive `mvn spring-boot:run` in the background. App runs on `http://localhost:7095`; QA credentials live in `.claude/qa-credentials.md` (gitignored).
- OTP for 2FA users is emitted to `C:\var\log\apps\online-banking-human.log` as `[QA] Token generated … clearToken` when `serviceConfig.logClearToken=true` (dev only).
