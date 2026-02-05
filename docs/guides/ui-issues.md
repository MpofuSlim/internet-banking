# UI Issues Review - InnBucks Online Banking

> **Status:** IN PROGRESS
> **Created:** 2026-01-29
> **Updated:** 2026-01-31
> **Priority:** Mixed (Critical to Low)

## Overview

Comprehensive UI/UX review identifying accessibility, security, mobile responsiveness, and usability issues across the online banking frontend. Total of 27 issues found (4 marked invalid after investigation).

## Progress Summary

| Category | Total | Fixed | In Progress | Pending |
|----------|-------|-------|-------------|---------|
| Critical (Security) | 3 | 3 | 0 | 0 |
| High (Mobile + A11y) | 8 | 2 | 0 | 3 |
| Medium (UX) | 8 | 2 | 0 | 5 |
| Low (Polish) | 6 | 0 | 0 | 6 |
| Architectural | 9 | 2 | 0 | 7 |
| Banking Best Practices | 10 | 0 | 0 | 10 |
| **Invalid (Not Issues)** | 4 | - | - | - |

---

## What Was Investigated

### Files Examined

| Category | Path | Purpose |
|----------|------|---------|
| Templates | `src/main/resources/templates/auth/` | Login, MFA, password change |
| Templates | `src/main/resources/templates/client/` | Client transaction views |
| Templates | `src/main/resources/templates/admin/` | Admin management views |
| Templates | `src/main/resources/templates/backoffice/` | Back office views |
| JavaScript | `src/main/resources/static/js/controllers/` | All frontend controllers |
| CSS | `src/main/resources/static/css/custom.css` | Custom styling |

### Search Patterns Used

```bash
# Find all innerHTML usage (XSS risk)
grep -rn "\.html\(" src/main/resources/static/js/

# Find empty aria-label attributes
grep -rn 'aria-label=""' src/main/resources/templates/

# Find fixed width styles
grep -rn 'min-width:' src/main/resources/templates/

# Find all AJAX error handlers
grep -rn "error: function" src/main/resources/static/js/
```

### Flow Traced

```
User Action → JavaScript Controller → AJAX Request → Response Handler → UI Update
                                                            ↓
                                                    (Issues found here)
```

### What Worked
- Glob/Grep searches found all relevant files quickly
- Reading specific line ranges identified exact issues
- Cross-referencing JS handlers with HTML templates revealed disconnect issues

### What Didn't Work
- Could not test actual runtime behavior (no browser execution)
- Could not verify WCAG contrast ratios without running the app
- Some issues may be mitigated by vendor CSS (HubSpot Front theme) - not reviewed

---

## CRITICAL ISSUES (3)

### ~~Issue 1: Session Logout Disabled~~ — INVALID

**Status:** NOT AN ISSUE

**File reviewed:** `src/main/resources/static/js/controllers/utils/session.js`

**Finding:** This file is **dead code** — not loaded anywhere. The actual session management is in `auth/session.js` which:
- Is loaded via `templates/fragments/scripts.html:65`
- Has working auto-logout (line 76-79)
- Has timeout warning modal (line 41-53)
- Has keep-alive AJAX endpoint (line 55-74)
- Has user activity detection (line 25-35)

**Action:** Delete the unused `utils/session.js` file (see Low Severity Issues).

---

### Issue 2: No Null Check on Toast Element

**Status:** RESOLVED

**File:** `src/main/resources/static/js/controllers/utils/helper.js`
**Lines:** 334-340

**Resolution Applied (2026-01-31):**
- Added null check for `appToastElement` with console warning fallback
- Changed `innerHTML` to `textContent` to prevent XSS (related to Issue 3)

```javascript
const appToastElement = document.getElementById('appToast');
if (!appToastElement) {
    console.warn('Toast element not found. Message:', heading, message);
    return;
}
appToastElement.querySelector('.toast-title').textContent = heading;
appToastElement.querySelector('.toast-body').textContent = message;
```

---

### Issue 3: XSS Risk via innerHTML

**Status:** RESOLVED

**Resolution Applied (2026-01-31):**

Fixed XSS vulnerabilities across 4 files by replacing unsafe `.html()` and `innerHTML` with safe alternatives:

| File | Fix Applied |
|------|-------------|
| `helper.js:335-336` | `innerHTML` → `textContent` |
| `users.js:124` | `.html()` → `.text()` |
| `transfers.js:226-231` | Static HTML template + `.text()` for dynamic currency values |
| `exchange-rates.js:23-33` | Safe DOM construction with jQuery `.attr()` and `.text()` |

**Example fix (transfers.js):**
```javascript
tranAlertText.html('Source account currency (<span class="currency-source"></span>) differs from beneficiary account currency (<span class="currency-dest"></span>).<br>Please verify and try again.');
tranAlertText.find('.currency-source').text(selectedAccount.currency);
tranAlertText.find('.currency-dest').text(response.currency);
```

**Note:** LOW risk `.html()` usages (static HTML badges, action buttons, formatted numbers) were left as-is since they don't use user-controlled data.

---

### Issue 4: Raw Error Responses Exposed

**Status:** RESOLVED

**Detailed Implementation Plan:** [`docs/plans/FIX_AJAX_ERROR_HANDLERS.md`](../plans/FIX_AJAX_ERROR_HANDLERS.md)

**Problem:** `response.responseText` often contains HTML stack traces or system details exposing server internals. Users reported seeing raw Cloudflare 504 HTML pages in the 2FA modal.

**Solution Implemented:**
1. Added centralized `getSafeErrorMessage()` utility to `helper.js`
2. Updated 26 AJAX error handlers across 11 files (4 phases)
3. Updated backend `DefaultExceptionHandler.java` to return JSON for `ValidationException`

**Files Modified:**
- `helper.js` - Added `getSafeErrorMessage()` utility
- `DefaultExceptionHandler.java` - Return JSON for validation errors
- Phase 1 (Auth): `login.js`, `multi-factor-auth.js`, `session.js`, `change-password.js`
- Phase 2 (Client): `beneficiaries.js`, `transactions.js`, `transfers.js`, `batch-transactions.js`
- Phase 3 (Backoffice): `corporate-accounts.js`, `batch-transactions.js`, `transaction-details.js`, `rtgs-transfer.js`
- Phase 4 (Admin): `user-profile.js`

**Completed:** 2026-01-31

---

## HIGH SEVERITY ISSUES (8)

### Issue 5: Password Label Wrong `for` Attribute

**Status:** RESOLVED

**File:** `src/main/resources/templates/auth/login.html`
**Line:** 185

**Problem:** The password label's `for` attribute pointed to "username" instead of "password", causing screen readers to incorrectly associate the label with the wrong field.

**Fix Applied:** Changed `for="username"` to `for="password"`.

**Completed:** 2026-01-31

---

### Issue 6: OTP Input Accessibility Issues

**Status:** PENDING

**File:** `src/main/resources/templates/auth/multi-factor-auth.html`
**Lines:** 205-284

**Current (6 OTP fields with these problems):**
```html
<input type="number" step="1" min="0" max="9"
       pattern="\d*"
       class="form-control code-input..."
       name="code1" id="twoStepCodeInput1"
       aria-label=""
       autocomplete="off">
```

**Problems:**
- Empty `aria-label=""` attributes
- Wrong `type="number"` (causes scroll/increment on mobile)
- `autocomplete="off"` breaks password managers

**Required Change (apply to all 6 fields, incrementing digit number):**
```html
<input type="text" inputmode="numeric"
       pattern="[0-9]"
       maxlength="1"
       class="form-control code-input..."
       name="code1" id="twoStepCodeInput1"
       aria-label="Digit 1 of 6"
       autocomplete="one-time-code">
```

---

### Issue 7: Password Toggle Not Keyboard Accessible

**Status:** RESOLVED

**Fix Applied (2026-01-31):**
Changed `<a href="javascript:;">` to `<button type="button">` for all 6 password toggle elements across 3 files. No JS changes needed - the HSTogglePassword library uses generic click events.

| File | Toggles Fixed |
|------|---------------|
| `templates/auth/login.html` | 1 |
| `templates/auth/change-password.html` | 2 |
| `templates/user/user-profile.html` | 3 |

**Changes per toggle:**
- Element: `<a>` → `<button type="button">`
- Added: `aria-label="Toggle password visibility"`
- Added: `border-0` class (removes button border)
- Added: `aria-hidden="true"` on icon

---

### ~~Issue 8: No Session Timeout Warning~~ — INVALID

**Status:** NOT AN ISSUE (Already implemented)

**Finding:** Session timeout warning is already implemented in:
- `auth/session.js:41-53` — Shows modal with countdown
- `layouts/layout.html:202-212` — Modal HTML exists (`#sessionTimeoutModal`)

The implementation includes:
- 60-second countdown before auto-logout
- "Click anywhere to extend session" prompt
- Cross-tab synchronization via localStorage

**No action needed.**

---

### Issue 9: Vague OTP Error Messages

**Status:** PENDING

**File:** `src/main/resources/static/js/controllers/auth/multi-factor-auth.js`
**Lines:** 70-84

**Problem:** Error messages don't tell users how many attempts remain or if account is locked.

**Required Change:**
```javascript
success: function (response) {
    if (isSuccessfulResponse(response)) {
        window.location.href = '/';
    } else {
        resetOtpInputFields();
        let message = response.responseDescription || 'Invalid code. Please try again.';
        if (response.attemptsRemaining !== undefined) {
            message += ` (${response.attemptsRemaining} attempts remaining)`;
        }
        if (response.locked) {
            message = 'Account locked due to too many failed attempts. Please contact support.';
        }
        authInputText.text(message);
        toggleElementVisibility('authInputTextDiv', true);
    }
}
```

**Backend Change Needed:** API should return `attemptsRemaining` and `locked` fields in response.

---

### Issue 10: Password Requirements Hidden Until Error

**Status:** RESOLVED

**Files:**
- `src/main/resources/templates/auth/change-password.html`
- `src/main/resources/templates/user/user-profile.html`

**Problem:** Requirements only showed after validation failed or via popover click.

**Fix Applied (2026-01-31):**

1. **change-password.html** - Added visible helper text:
```html
<div class="form-text text-white-70 mb-2" style="font-size: 0.8rem;">
    8-30 characters with at least 1 uppercase, 1 lowercase, 1 number, and 1 special character.
</div>
```

2. **Both files** - Simplified error messages to avoid redundancy:
```html
<!-- change-password.html -->
<span class="invalid-feedback">Password does not meet the requirements above.</span>

<!-- user-profile.html (already had form-text helper) -->
<span class="invalid-feedback">Password does not meet the requirements below.</span>
```

Users now see password requirements immediately. Error messages reference the visible requirements instead of repeating them.

---

### Issue 11: Password Mismatch Error Not Shown — NOT AN ISSUE

**Status:** NOT AN ISSUE (Verified 2026-01-31)

**File:** `src/main/resources/templates/auth/change-password.html`

**Finding:** The error message IS being shown. The current implementation uses a combined message:
```html
<span class="invalid-feedback">Passwords do not match or meet the required criteria</span>
```

This message covers both validation failures (mismatch and requirements) in one clear statement. With Issue 10 now fixed (requirements shown upfront), users have full context when this error appears.

**No action needed.**

---

### Issue 12: Site Not Mobile Friendly

**Status:** PENDING

**Files:** Multiple templates and `custom.css`

**Problem:** The site lacks proper mobile responsiveness. While Bootstrap grid classes are used, there are:
- No custom `@media` queries in `custom.css` for responsive overrides
- Hardcoded widths that break on small screens (e.g., `min-width: 400px`)
- Tables that overflow on mobile without horizontal scroll
- Form layouts that don't stack properly on mobile
- Sidebar/navigation not optimized for mobile

**Areas Requiring Mobile Optimization:**

| Area | File(s) | Issue |
|------|---------|-------|
| Transaction search | `client/transactions.html:28` | Fixed `min-width: 400px` |
| Data tables | Multiple templates | No horizontal scroll wrapper |
| Forms | `client/transfer.html`, `batch-payments.html` | Multi-column forms don't stack |
| Sidebar | `fragments/sidebar.html` | No mobile collapse behavior |
| Modals | Multiple templates | May overflow on small screens |

**Required Changes:**

1. **Add responsive CSS to `custom.css`:**
```css
/* Mobile-first responsive overrides */
@media (max-width: 576px) {
    /* Fix fixed-width elements */
    [style*="min-width: 400px"],
    [style*="min-width:400px"] {
        min-width: 100% !important;
    }

    /* Make tables scrollable */
    .table-responsive-wrapper {
        overflow-x: auto;
        -webkit-overflow-scrolling: touch;
    }

    /* Stack form columns */
    .row > [class*="col-md"],
    .row > [class*="col-lg"] {
        flex: 0 0 100%;
        max-width: 100%;
    }

    /* Reduce padding on mobile */
    .card-body {
        padding: 1rem;
    }

    /* Adjust modal width */
    .modal-dialog {
        margin: 0.5rem;
    }
}

@media (max-width: 768px) {
    /* Hide non-essential columns on tablet */
    .hide-on-tablet {
        display: none !important;
    }

    /* Adjust sidebar */
    .navbar-vertical {
        position: fixed;
        transform: translateX(-100%);
        transition: transform 0.3s ease;
    }

    .navbar-vertical.show {
        transform: translateX(0);
    }
}
```

2. **Wrap all data tables:**
```html
<div class="table-responsive">
    <table class="table">...</table>
</div>
```

3. **Add viewport meta tag check** (should exist in layout):
```html
<meta name="viewport" content="width=device-width, initial-scale=1.0">
```

4. **Test breakpoints:**
   - 320px (small phone)
   - 375px (iPhone)
   - 576px (Bootstrap sm)
   - 768px (Bootstrap md/tablet)

**Testing Checklist:**
- [ ] All pages render without horizontal scroll at 320px
- [ ] Forms are usable on mobile (inputs not cut off)
- [ ] Tables scroll horizontally within container
- [ ] Navigation is accessible on mobile
- [ ] Modals don't overflow screen
- [ ] Touch targets are at least 44x44px

---

## MEDIUM SEVERITY ISSUES (8)

### Issue 13: Generic Alt Text

**Status:** RESOLVED

**Fix Applied (2026-01-31):**
Replaced `alt="Image Description"` with `alt=""` across 14 template files. These are decorative images (icons next to text labels, illustrations with explanatory text) - per WCAG guidelines, decorative images should have empty alt to avoid cluttering screen reader experience.

| Category | Files Fixed |
|----------|-------------|
| Error pages | `page-not-found.html`, `internal-server-error.html`, `access-denied.html` |
| Client templates | `transfer.html`, `index.html`, `batch-payment-details.html`, `transaction-details.html`, `service-request-detail.html` |
| Backoffice templates | `transaction-details.html`, `rtgs-transfer.html`, `batch-payment-details.html`, `corporate-authorizations.html`, `corporate-transactions.html` |
| Other | `admin/users.html`, `fragments/corporate-client.html` |

**Total instances fixed:** 80+

---

### Issue 14: Inconsistent Loading States

**Status:** PENDING

**File:** `src/main/resources/static/js/controllers/client/transfers.js`
**Lines:** 187-188

**Problem:** Empty `beforeSend` handlers - no loading indicator.

**Required Change:** Add consistent loading pattern to all AJAX calls:
```javascript
beforeSend: function () {
    showLoadingSpinner();
    disableSubmitButton();
},
complete: function () {
    hideLoadingSpinner();
    enableSubmitButton();
}
```

---

### Issue 15: Toast Missing aria-live — NOT AN ISSUE

**Status:** NOT AN ISSUE (Verified 2026-01-31)

**Location:** `src/main/resources/templates/layouts/layout.html:191-200`

**Finding:** The toast already has proper accessibility attributes:

```html
<div id="appToast" class="position-fixed text-white toast hide" role="alert"
     aria-live="assertive" aria-atomic="true"
     style="top: 20px; right: 20px; z-index: 1000;">
    <div class="toast-header">
        <strong class="me-auto toast-title"></strong>
        <small class="text-muted">just now</small>
        <button type="button" class="btn-close" data-bs-dismiss="toast" aria-label="Close"></button>
    </div>
    <div class="toast-body"></div>
</div>
```

| Attribute | Value | Status |
|-----------|-------|--------|
| `role` | `"alert"` | ✅ Present |
| `aria-live` | `"assertive"` | ✅ Present |
| `aria-atomic` | `"true"` | ✅ Present |

**No action needed.**

---

### Issue 16: Logo tabindex=-1 but Clickable

**Status:** PENDING

**File:** `src/main/resources/templates/auth/login.html`
**Line:** 168

**Current:**
```html
<a class="d-flex justify-content-center mb-3" href="#" tabindex="-1">
```

**Required Change (Option 1 - make focusable):**
```html
<a class="d-flex justify-content-center mb-3" href="/" aria-label="InnBucks home">
```

**Required Change (Option 2 - make non-interactive):**
```html
<div class="d-flex justify-content-center mb-3">
    <img src="/logo.png" alt="InnBucks logo">
</div>
```

---

### Issue 17: Fixed Width Breaks Mobile

**Status:** PENDING

**File:** `src/main/resources/templates/client/transactions.html`
**Line:** 28

**Note:** This is now covered under Issue 12 (Mobile Friendly) but listed here for specific fix.

**Current:**
```html
<div class="input-group..." style="min-width: 400px;">
```

**Required Change:**
```html
<div class="input-group..." style="min-width: min(400px, 100%);">
```

---

### Issue 18: No Confirmation for Defer Action

**Status:** PENDING

**File:** `src/main/resources/static/js/controllers/client/transfers.js`
**Lines:** 116-118

**Required Change:**
```javascript
$(document).on('click', '.tranDeferAuthBtn', function () {
    if (confirm('Are you sure you want to defer this transaction?')) {
        window.location.href = `/transactions/${tranIdHiddenInput.val()}`;
    }
});
```

---

### Issues 19-21: Additional Medium Issues

**Status:** PENDING

| # | Issue | File | Required Change |
|---|-------|------|-----------------|
| 19 | No contrast check on auth background | `custom.css:118-123` | Add semi-transparent overlay behind text |
| 20 | Truncated text no tooltip | `transactions.js:29-30` | Add `title` attribute: `$(nTd).attr('title', oData.beneficiaryName)` |
| 21 | Missing focus indicators | `custom.css` | Add `:focus-visible` styles (see below) |

**Focus indicator CSS to add:**
```css
:focus-visible {
    outline: 2px solid #0d6efd;
    outline-offset: 2px;
}

.btn:focus-visible,
.form-control:focus-visible {
    box-shadow: 0 0 0 0.25rem rgba(13, 110, 253, 0.25);
}
```

---

## LOW SEVERITY ISSUES (6)

**Status:** ALL PENDING

| # | Issue | File | Required Change |
|---|-------|------|-----------------|
| 22 | Unused CSS rules | `custom.css:1-4` | Audit and remove dead code |
| 23 | Inconsistent error styling | Multiple | Create shared error component |
| 24 | No double-submit prevention | `admin/users.js` | Disable button on submit |
| 25 | Account masking not explained | `transfer.html:145` | Add helper text explaining format |
| 26 | No rate limit feedback | Multiple | Add "Too many requests" handling in AJAX error |
| 27 | Dead code: unused session.js | `utils/session.js` | Delete file (active impl is in `auth/session.js`) |

---

## Implementation Phases

### Phase 1: Critical Security (Do First)

| Task | File | Issue # | Status |
|------|------|---------|--------|
| Add null checks | `helper.js:334-340` | 2 | **COMPLETE** |
| Fix XSS vulnerabilities | `helper.js`, `users.js`, `transfers.js`, `exchange-rates.js` | 3 | **COMPLETE** |
| Sanitize error responses | All AJAX error handlers | 4 | **COMPLETE** |

### Phase 2: Mobile Friendly (HIGH Priority)

| Task | File | Issue # | Status |
|------|------|---------|--------|
| Add responsive CSS media queries | `custom.css` | 12 | PENDING |
| Wrap tables in `.table-responsive` | Multiple templates | 12 | PENDING |
| Fix fixed-width elements | `transactions.html`, etc. | 12, 17 | PENDING |
| Test all breakpoints (320px, 576px, 768px) | All pages | 12 | PENDING |

### Phase 3: Accessibility (Required for Compliance)

| Task | File | Issue # | Status |
|------|------|---------|--------|
| Fix OTP field accessibility | `multi-factor-auth.html:205-284` | 6 | PENDING |
| Fix password label `for` attribute | `login.html:185` | 5 | **COMPLETE** |
| Make password toggle keyboard accessible | `login.html`, `change-password.html`, `user-profile.html` | 7 | **COMPLETE** |
| ~~Add `aria-live` to toast~~ | Layout template | 15 | **NOT AN ISSUE** |
| Fix alt text | Multiple templates (14 files) | 13 | **COMPLETE** |

### Phase 4: UX Improvements

| Task | File | Issue # | Status |
|------|------|---------|--------|
| Show password requirements upfront | `change-password.html` | 10 | **COMPLETE** |
| Add loading indicators consistently | Multiple JS files | 14 | PENDING |
| Add confirmation dialogs | `transfers.js:116-118` | 18 | PENDING |

### Phase 5: Polish

| Task | File | Issue # | Status |
|------|------|---------|--------|
| Add tooltips for truncated text | `transactions.js:29-30` | 20 | PENDING |
| Add focus indicators | `custom.css` | 21 | PENDING |
| Clean up unused CSS | `custom.css` | 22 | PENDING |
| Delete dead code | `utils/session.js` | 27 | PENDING |

---

## Testing Checklist

After implementing fixes, verify:

### Security
- [ ] Error messages don't expose system details
- [ ] No XSS via currency or account names
- [ ] Toast shows safely (no innerHTML injection)

### Mobile Friendly
- [ ] All pages render without horizontal scroll at 320px
- [ ] Forms are usable on mobile (inputs not cut off)
- [ ] Tables scroll horizontally within container
- [ ] Navigation is accessible on mobile
- [ ] Modals don't overflow screen
- [ ] Touch targets are at least 44x44px

### Accessibility
- [ ] OTP fields work with screen reader (NVDA/VoiceOver)
- [ ] Tab through login form reaches all interactive elements
- [ ] Password toggle works with keyboard only
- [ ] Toast notifications are announced by screen readers
- [ ] All images have descriptive alt text

---

## Files to Modify (Summary)

```
src/main/resources/static/js/controllers/
├── utils/session.js              # Issue 27 (delete - dead code)
├── utils/helper.js               # Issues 2, 3, 4 (getSafeErrorMessage)
├── client/transfers.js           # Issues 3, 4, 14, 18
├── client/transactions.js        # Issue 20
├── auth/multi-factor-auth.js     # Issues 4, 9
└── auth/change-password.js       # Issues 4, 11

src/main/resources/templates/
├── auth/login.html               # Issues 5, 7, 16
├── auth/multi-factor-auth.html   # Issue 6
├── auth/change-password.html     # Issue 10
├── client/transactions.html      # Issues 12, 17
├── client/transfer.html          # Issue 13
├── Multiple templates            # Issue 12 (table-responsive wrappers)
└── layouts/layout.html           # Issue 15 (toast aria-live)

src/main/resources/static/css/
└── custom.css                    # Issues 12 (mobile), 19, 21, 22
```

---

## ARCHITECTURAL ISSUES

### Issue A1: Massive Code Duplication in Batch Controllers (HIGH)

**Status:** PENDING

**Files:**
- `static/js/controllers/client/batch-transactions.js` (482 lines)
- `static/js/controllers/backoffice/retail/batch-transactions.js` (483 lines)

**Problem:** These files are nearly identical, duplicating approval workflows, auth token handling, and batch operation logic.

**Recommendation:** Extract shared logic to `js/modules/approval-workflow.js`:
```javascript
// approval-workflow.js
export const ApprovalWorkflow = {
    initiateApproval(resourceId, action, callbacks) { /* shared logic */ },
    resendAuthToken(resourceId, callbacks) { /* shared logic */ },
    validateToken(resourceId, token, callbacks) { /* shared logic */ },
    approveAction(resourceId, callbacks) { /* shared logic */ },
    rejectAction(resourceId, reason, callbacks) { /* shared logic */ }
};
```

**Savings:** ~300 lines of duplicate code

---

### Issue A2: Authorization/2FA Code Duplicated Across 5+ Files

**Status:** PENDING

**Files with duplicate 2FA handling:**
- `client/transfers.js`
- `client/batch-transactions.js`
- `backoffice/retail/batch-transactions.js`
- `backoffice/retail/rtgs-transfer.js`

**Pattern repeated:**
```javascript
// This pattern appears 5+ times:
function initiateApproval() { /* 50+ lines */ }
function resendAuthToken() { /* 30+ lines */ }
function validateAndApprove() { /* 40+ lines */ }
```

**Recommendation:** Same as A1 - extract to shared module.

---

### Issue A3: CSS Banner Styles Duplication

**Status:** PENDING

**File:** `static/css/custom.css`

**Current (8 near-identical classes):**
```css
.home-background { height: 141px; border-radius: 19px 19px 0 0; background: url('/img/bg/home-bg.jpg'); ... }
.accounts-background { height: 141px; border-radius: 19px 19px 0 0; background: url('/img/bg/accounts-bg.jpg'); ... }
.transfer-background { height: 141px; border-radius: 19px 19px 0 0; background: url('/img/bg/transfer-bg.jpg'); ... }
/* ... 5 more identical patterns */
```

**Recommendation:** Use CSS custom properties and single class:
```css
:root {
    --banner-height: 141px;
    --banner-radius: 19px;
}

.page-banner {
    height: var(--banner-height);
    border-radius: var(--banner-radius) var(--banner-radius) 0 0;
    background-size: cover;
    background-position: center;
}

/* Page-specific backgrounds via data attribute */
.page-banner[data-page="home"] { background-image: url('/img/bg/home-bg.jpg'); }
.page-banner[data-page="accounts"] { background-image: url('/img/bg/accounts-bg.jpg'); }
```

**Savings:** ~40 lines CSS

---

### Issue A4: DataTable Configuration Duplicated

**Status:** PENDING

**Files with duplicate DataTable setup:**
- `client/transactions.js`
- `client/batch-transactions.js`
- `client/accounts.js`
- `admin/users.js`
- `backoffice/retail/transaction-history.js`
- Plus 5+ more files

**Repeated pattern:**
```javascript
initServerSideDataTable({
    columns: [
        { data: 'created', render: (data) => moment(data).format("DD MMM YYYY HH:mm") },
        { data: 'amount', render: (data) => formatAmount(data) },
        // ... same columns repeated
    ]
});
```

**Recommendation:** Create DataTable factory in `helper.js`:
```javascript
const DataTableConfigs = {
    transactionColumns: () => [
        { data: 'created', render: formatDateColumn },
        { data: 'amount', render: formatAmountColumn },
        { data: 'status', render: formatStatusBadge }
    ],
    userColumns: () => [ /* ... */ ],
    batchColumns: () => [ /* ... */ ]
};

// Usage:
initServerSideDataTable({
    columns: DataTableConfigs.transactionColumns()
});
```

---

### Issue A5: No JavaScript Module System

**Status:** PENDING

**Problem:** 32 JavaScript files all use global namespace with identical variable names:
```javascript
// Every file has:
const setup = { ... }
const events = { ... }
const helper = { ... }
```

Risk of variable collisions and no dependency management.

**Recommendation:** Convert to ES6 modules or namespace pattern:
```javascript
// Option 1: ES6 Modules (requires build tool)
import { formatAmount, displayToaster } from './utils/helper.js';
export const TransferController = { ... };

// Option 2: Namespace pattern (no build tool needed)
window.InnBucks = window.InnBucks || {};
window.InnBucks.TransferController = (function() {
    const setup = { ... };
    return { init: setup.init };
})();
```

---

### Issue A6: Hardcoded Theme Colors (Bug Found)

**Status:** RESOLVED

**Fix Applied (2026-01-31):**
Fixed missing `#` in dark color hex value across 7 files:

| File | Change |
|------|--------|
| `templates/layouts/layout.html` | `"dark": "132144"` → `"dark": "#132144"` |
| `templates/auth/login.html` | `"dark": "132144"` → `"dark": "#132144"` |
| `templates/auth/change-password.html` | `"dark": "132144"` → `"dark": "#132144"` |
| `templates/auth/multi-factor-auth.html` | `"dark": "132144"` → `"dark": "#132144"` |
| `templates/error/page-not-found.html` | `"dark": "132144"` → `"dark": "#132144"` |
| `templates/error/internal-server-error.html` | `"dark": "132144"` → `"dark": "#132144"` |
| `templates/error/access-denied.html` | `"dark": "132144"` → `"dark": "#132144"` |

---

### Issue A7: Modal Templates Not Extracted to Fragments

**Status:** PENDING

**Problem:** Approval modals are hardcoded in each page template instead of being shared fragments.

**Files with duplicate modal HTML:**
- `client/transfer.html`
- `client/batch-payment-details.html`
- `backoffice/retail/batch-payment-details.html`
- `backoffice/retail/rtgs-transfer.html`

**Recommendation:** Create `fragments/approval-modal.html`:
```html
<th:block th:fragment="approvalModal(modalId, title)">
    <div class="modal fade" th:id="${modalId}">
        <div class="modal-dialog">
            <div class="modal-content">
                <div class="modal-header">
                    <h5 class="modal-title" th:text="${title}"></h5>
                </div>
                <!-- Shared body structure -->
            </div>
        </div>
    </div>
</th:block>
```

**Usage:**
```html
<th:block th:replace="~{fragments/approval-modal :: approvalModal('transferApprovalModal', 'Approve Transfer')}" />
```

---

### Issue A8: Unused Vendor Libraries

**Status:** PENDING

**Location:** `static/vendor/`

**Libraries loaded but not used:**
- Quill (rich text editor) - ~200KB
- FullCalendar - ~150KB
- JSZip/PDFMake (DataTables export) - ~300KB
- Multiple HS-* plugins not referenced in scripts

**Recommendation:** Audit vendor usage and remove unused libraries.

---

### Issue A9: Dark Mode Resets on Every Page Navigation

**Status:** RESOLVED

**Fix Applied (2026-02-01):**

1. **Removed theme-clearing code** from `templates/fragments/scripts.html:14`:
   - Removed `localStorage.removeItem('hs_theme')` which was clearing theme on every page load

2. **Added dark theme CSS preload** to error pages:
   - `templates/error/page-not-found.html`
   - `templates/error/internal-server-error.html`
   - `templates/error/access-denied.html`

```html
<link as="style" data-hs-appearance="dark" href="/css/theme-dark.min.css" rel="preload">
```

Dark mode now persists across all page navigations including error pages.

---

## Architectural Implementation Phases

### Phase A1: Quick Wins (1-2 days)

| Task | Impact | Effort | Status |
|------|--------|--------|--------|
| Fix dark color bug in layout.html | Low | 5 min | **COMPLETE** |
| Consolidate CSS banner styles | Medium | 2 hours | PENDING |
| Add CSS custom properties | Medium | 2 hours | PENDING |

### Phase A2: Code Consolidation (1 week)

| Task | Impact | Effort | Status |
|------|--------|--------|--------|
| Extract approval-workflow.js module | HIGH | 2 days | PENDING |
| Create DataTable config factory | Medium | 4 hours | PENDING |
| Extract modal fragments | Medium | 1 day | PENDING |

### Phase A3: Architecture Improvements (2+ weeks)

| Task | Impact | Effort | Status |
|------|--------|--------|--------|
| Convert to ES6 modules/namespaces | Medium | 1 week | PENDING |
| Audit and remove unused vendors | Low | 2 days | PENDING |
| Document component library | Low | 1 week | PENDING |

---

## BANKING-SPECIFIC BEST PRACTICES

### What's Already Good

| Practice | Status | Location |
|----------|--------|----------|
| Multi-step transfer confirmation | Implemented | `transfer.html` - 3-step wizard |
| Currency formatting | Implemented | `helper.js:42-63` - `formatAmount()` |
| Session timeout with warning | Implemented | `auth/session.js` |
| 2FA for sensitive operations | Implemented | Throughout approval flows |
| Maker-Checker workflow | Implemented | Authorization service |
| Transaction status badges | Implemented | `helper.js` - `getTranDisplayBadge()` |
| Account masking | Implemented | `0063******21` format |
| PDF/Export for statements | Implemented | DataTables export buttons |

---

### Missing/Recommended Practices

| # | Practice | Priority | Effort | Impact | Status |
|---|----------|----------|--------|--------|--------|
| B1 | Large transaction warning | HIGH | Low | Prevents costly mistakes | PENDING |
| B2 | Timezone handling | MEDIUM | Medium | Accuracy for audits | PENDING |
| B3 | Copy-to-clipboard | LOW | Low | Convenience | PENDING |
| B4 | Balance in transfer form | HIGH | Low | Better UX | PENDING |
| B5 | Insufficient funds pre-check | HIGH | Low | Prevents failed transactions | PENDING |
| B6 | Print receipt | LOW | Medium | Professional output | PENDING |
| B7 | Keyboard shortcuts | LOW | Low | Power user efficiency | PENDING |
| B8 | Form auto-save | MEDIUM | Medium | Prevents data loss | PENDING |
| B9 | Beneficiary nicknames | LOW | Low | Easier identification | PENDING |
| B10 | Repeat/favorite transactions | LOW | Medium | Time savings | PENDING |

---

## COMPLETE ISSUE SUMMARY

| Category | Count | Fixed | In Progress | Pending |
|----------|-------|-------|-------------|---------|
| Critical (Security) | 3 | 3 | 0 | 0 |
| High (Mobile + A11y) | 6 | 2 | 0 | 3 |
| Medium (UX) | 8 | 2 | 0 | 5 |
| Low (Polish) | 6 | 0 | 0 | 6 |
| Architectural | 9 | 2 | 0 | 7 |
| Banking Best Practices | 10 | 0 | 0 | 10 |
| **Invalid (Not Issues)** | 4 | - | - | - |
| **Total Active** | **42** | **9** | **0** | **31** |

---

## Related Documentation

- [`docs/guides/potential-issues.md`](potential-issues.md) - Known security issues
- [`docs/plans/FIX_AJAX_ERROR_HANDLERS.md`](../plans/FIX_AJAX_ERROR_HANDLERS.md) - **Issue 4 implementation plan**
- [`docs/plans/ADD_RATE_LIMITING.md`](../plans/ADD_RATE_LIMITING.md) - Rate limiting implementation plan
- [`CLAUDE.md`](../../CLAUDE.md) - Project patterns and conventions

---

## Changelog

| Date | Change |
|------|--------|
| 2026-01-29 | Initial review completed, 27 issues documented |
| 2026-01-31 | Issue 4 (Raw Error Responses) - full implementation plan created |
| 2026-01-31 | Moved from `docs/plans/` to `docs/guides/` with updated naming |
| 2026-01-31 | Issue 4 (Raw Error Responses) - RESOLVED. All 4 phases complete |
| 2026-01-31 | Issue 5 (Password Label Wrong `for` Attribute) - RESOLVED |
| 2026-01-31 | Issue 10 (Password Requirements Hidden Until Error) - RESOLVED |
| 2026-01-31 | Issue 11 (Password Mismatch Error Not Shown) - NOT AN ISSUE |
| 2026-01-31 | Issue A6 (Hardcoded Theme Colors Bug) - RESOLVED (7 files fixed) |
| 2026-01-31 | Issue 7 (Password Toggle Not Keyboard Accessible) - RESOLVED (6 toggles in 3 files) |
| 2026-01-31 | Issue 2 (No Null Check on Toast) - RESOLVED |
| 2026-01-31 | Issue 3 (XSS Risk via innerHTML) - RESOLVED (4 files fixed) |
| 2026-01-31 | Issue 15 (Toast Missing aria-live) - NOT AN ISSUE (already implemented) |
| 2026-01-31 | Issue 13 (Generic Alt Text) - RESOLVED (80+ instances in 14 files) |
| 2026-02-01 | Issue A9 (Dark Mode Resets on Navigation) - RESOLVED |
