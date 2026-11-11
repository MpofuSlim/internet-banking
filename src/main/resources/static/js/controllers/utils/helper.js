// Dark mode swaps stylesheets without marking <html>, so custom.css has no selector to hang
// per-theme overrides on. Mirror the active HS appearance onto a global `theme-dark` class and
// keep it in sync with the theme switcher — lets CSS carry theme-specific tweaks app-wide
// (e.g. the legible status-badge amber, which differs between light and dark).
(function mirrorThemeAppearance() {
    var apply = function (theme) {
        document.documentElement.classList.toggle('theme-dark', theme === 'dark');
    };
    if (typeof HSThemeAppearance !== 'undefined') {
        apply(HSThemeAppearance.getAppearance());
    }
    window.addEventListener('on-hs-appearance-change', function (e) { apply(e.detail); });
})();

function isNullOrUndefined(value) {
    return value === null || value === '' || value === undefined;
}

function isNaNOrUndefined(value) {
    return value === null || value === '' || value === undefined || isNaN(value);
}

function isArray(value) {
    return !isNullOrUndefined(value) && value instanceof Array
}

function hashUUIDToSeed(uuid) {
    // Hash the UUID using a simple hash function, then convert it to a number
    let hash = 0;
    for (let i = 0; i < uuid.length; i++) {
        hash = (hash << 5) - hash + uuid.charCodeAt(i);
    }
    return Math.abs(hash);  // Ensure positive numbers
}

function appendUrlParam(url, fieldName, fieldValue) {

    if (!isNullOrUndefined(url) && !isNullOrUndefined(fieldName)
        && !isNullOrUndefined(fieldValue)) {

        if (url.indexOf('?') === -1) {
            url = `${url}?${fieldName}=${fieldValue}`;
        } else {
            url = `${url}&${fieldName}=${fieldValue}`;
        }

    }

    return url;
}

function formatDate(strDate){
    return moment(strDate).format("DD MMM YYYY HH:mm")
}

// Human-readable file size: 0 B / 243 B / 2.5 KB / 1.2 MB. Use everywhere so a small file
// never reads as "0.0 MB". Shared by the transfer form, transaction details and back office.
function formatBytes(bytes) {
    if (!bytes) return '0 B';
    var units = ['B', 'KB', 'MB', 'GB'];
    var i = 0;
    while (bytes >= 1024 && i < units.length - 1) { bytes /= 1024; i++; }
    return bytes.toFixed(i === 0 ? 0 : 1) + ' ' + units[i];
}

function formatAmount(amount, currency, decimalPlaces) {

    if (isNullOrUndefined(decimalPlaces)){
        decimalPlaces = 2;
    }

    if (!isNaNOrUndefined(amount)) {
        amount = parseFloat(amount);

        let isAmountNegative = amount < 0;
        amount = isAmountNegative ? Math.abs(amount) : amount;
        amount = amount.toFixed(decimalPlaces).replace(/\d(?=(\d{3})+\.)/g, '$&,');

        // '' is a deliberate "no symbol" (the caller renders the currency code itself);
        // only a missing currency falls back to the legacy "$" prefix. Trimming keeps a
        // single space whether callers pass 'USD' or 'USD '.
        if (currency !== null && currency !== undefined) {
            const code = String(currency).trim();
            const prefix = code === '' ? '' : code + ' ';
            return isAmountNegative ? `(${prefix + amount})` : prefix + amount;
        }

        return isAmountNegative ? `($${amount})` : '$' + amount;
    }

    return '- - -';
}

function getAmountDisplay(amount, currency) {
    const formattedAmount = formatAmount(amount, currency);
    if (formattedAmount === '- - -') {
        return '<span class="badge badge-dark">- - -</span>'
    }

    if (!isNaNOrUndefined(amount) && amount >= 1000) {
        return `<span class="badge badge-success">${formattedAmount}</span>`
    } else if (!isNaNOrUndefined(amount) && amount > 0 && amount < 1000) {
        return `<span class="badge badge-warning">${formattedAmount}</span>`
    } else {
        return `<span class="badge badge-danger">${formattedAmount}</span>`
    }
}

function getFullStatementAmountDisplay(amount, currency, entryType) {
    const formattedAmount = formatAmount(amount, currency);
    if (formattedAmount === '- - -') {
        return formattedAmount;
    }

    if (entryType === 'CR') {
        return `<span class="text-success fw-bold">${formattedAmount}</span>`
    } else if (entryType === 'DR') {
        return `<span class="text-danger fw-bold">${formattedAmount}</span>`
    } else {
        return {formattedAmount}
    }
}

function getDisplayStatus(status) {
    if (status === true) {
        return `<span class="badge badge-success">
            <i class="fa fa-check-square-o"></i>
        </span>`;
    } else if (status === false) {
        return `<span class="badge badge-danger">
            <i class="fa fa-remove"></i>
        </span>`;
    } else {
        return `<span class="badge badge-warning">
            <i class="fa fa-minus"></i>
        </span>`;
    }
}

function getTranDisplayBadge(displayText, state, responseCode, isBatch = false, extendedType = null) {

    if (isNullOrUndefined(displayText)) {
        displayText = '---';
    }

    let badgeColor = '';
    let legendColor = '';

    if (state === 'COMPLETED' && isBatch) {
        displayText = "BATCH COMPLETED";
        legendColor = 'bg-success';
        badgeColor = 'bg-soft-success text-success';
    } else if (state === 'BULK_DEBIT_FAILED' && isBatch) {
        displayText = "BATCH DEBIT FAILED";
        legendColor = 'bg-danger';
        badgeColor = 'bg-soft-danger text-danger';
    } else if (extendedType === 'TELEGRAPHIC' && state === 'COMPLETED') {
        // TELEGRAPHIC is settled off-system by International Banking (SWIFT), not through core
        // banking — it deliberately keeps a non-"000" response code, so it must NOT fall through
        // to the generic "TRAN FAILED" branch below. COMPLETED here means the wire was sent on
        // SWIFT and confirmed (the "Processed" step); "Processed" (not "completed") is deliberate
        // for a cross-border wire whose beneficiary credit is downstream of the bank.
        displayText = "PROCESSED";
        legendColor = 'bg-success';
        badgeColor = 'bg-soft-success text-success';
    } else if (extendedType === 'TELEGRAPHIC' && state === 'AUTH_APPROVED') {
        // Long-lived state for TELEGRAPHIC: client-approved, awaiting International Banking.
        displayText = "SUBMITTED FOR PROCESSING";
        legendColor = 'bg-info';
        badgeColor = 'bg-soft-info text-info';
    } else if (state === 'COMPLETED' && responseCode === "000") {
        displayText = "TRAN SUCCESSFUL";
        legendColor = 'bg-success';
        badgeColor = 'bg-soft-success text-success';
    } else if (state === 'COMPLETED' && responseCode !== "000") {
        displayText = "TRAN FAILED";
        legendColor = 'bg-danger';
        badgeColor = 'bg-soft-danger text-danger';
    } else if (state === 'INITIATED') {
        displayText = 'APPROVAL PENDING';
        legendColor = 'bg-primary';
        badgeColor = 'bg-soft-primary text-primary';
    } else if (state === 'PENDING_BULK_DEBIT') {
        displayText = 'BULK DEBIT PENDING';
        legendColor = 'bg-primary';
        badgeColor = 'bg-soft-primary text-primary';
    } else if (state === 'AUTH_APPROVED') {
        displayText = 'AUTH APPROVED';
        legendColor = 'bg-info';
        badgeColor = 'bg-soft-info text-info';
    } else if (state === 'REJECTED') {
        legendColor = 'bg-danger';
        badgeColor = 'bg-soft-danger text-danger';
    } else if (state === 'ERROR' || state === 'FAILED') {
        legendColor = 'bg-danger';
        badgeColor = 'bg-soft-danger text-danger';
    } else if (state === 'PARTIALLY_APPROVED') {
        displayText = 'PARTIALLY APPROVED';
        legendColor = 'bg-primary';
        badgeColor = 'bg-soft-primary text-primary';
    } else if (state === 'APPROVED') {
        legendColor = 'bg-info';
        badgeColor = 'bg-soft-info text-info';
    } else if (state === 'ON_HOLD') {
        displayText = 'ON HOLD';
        legendColor = 'bg-warning';
        badgeColor = 'bg-soft-warning text-warning';
    } else if (state === 'PENDING_BANK_APPROVAL') {
        displayText = 'PENDING BANK APPROVAL';
        legendColor = 'bg-info';
        badgeColor = 'bg-soft-info text-info';
    } else if (state === 'PENDING_DEBTOR_APPROVAL') {
        // Invoice discounting: the debtor (anchor) has it. Warning tone on purpose — on the debtor's own
        // list it is the one row that is THEIR turn. The caller supplies the wording (it differs by side).
        legendColor = 'bg-warning';
        badgeColor = 'bg-soft-warning text-warning';
    } else if (state === 'BANK_APPROVED') {
        // the caller supplies the wording: the supplier reads it as "pending disbursement", the
        // anchor as "approved by the bank", the bank as plain "approved"
        legendColor = 'bg-success';
        badgeColor = 'bg-soft-success text-success';
    } else if (state === 'SUBMITTED') {
        legendColor = 'bg-success';
        badgeColor = 'bg-soft-success text-success';
    } else if (state === 'DISBURSED') {
        legendColor = 'bg-success';
        badgeColor = 'bg-soft-success text-success';
    } else if (state === 'MATURED') {
        legendColor = 'bg-warning';
        badgeColor = 'bg-soft-warning text-warning';
    } else if (state === 'OVERDUE') {
        legendColor = 'bg-danger';
        badgeColor = 'bg-soft-danger text-danger';
    } else if (state === 'PROCESSING') {
        legendColor = 'bg-info';
        badgeColor = 'bg-soft-info text-info';
    } else if (state === 'CANCELLED') {
        legendColor = 'bg-secondary';
        badgeColor = 'bg-soft-secondary text-secondary';
    } else {
        // Unmapped state: humanize the raw enum (e.g. BULK_DEBIT_APPROVED -> BULK DEBIT APPROVED)
        displayText = displayText.replaceAll('_', ' ');
        legendColor = 'bg-dark';
        badgeColor = 'bg-soft-primary text-dark';
    }

    return `<span class="badge ${badgeColor}">
            <span class="legend-indicator ${legendColor}"></span>
            ${displayText}
            </span>`;
}

/**
 * Render a humanised status label inside a Bootstrap soft-badge.
 * Used by getBeneficiaryStatusBadge / getStandingOrderStatusBadge below — and
 * by any future feature that needs the same status → badge mapping.
 *
 * @param statusMap object mapping status enum strings to bootstrap badge classes
 *                  (e.g. {ACTIVE: 'bg-soft-success text-success'})
 * @param status    the raw enum string from the server (e.g. 'PARTIALLY_APPROVED')
 */
function getStatusBadge(statusMap, status) {
    if (!status) return '<span class="badge bg-soft-secondary text-secondary">- - -</span>';
    var badgeClass = statusMap[status] || 'bg-soft-secondary text-secondary';
    var label = $('<span>').text(status.replaceAll('_', ' ')).html();
    return '<span class="badge ' + badgeClass + '">' + label + '</span>';
}

const beneficiaryStatusMap = {
    'INITIATED': 'bg-soft-primary text-primary',
    'PARTIALLY_APPROVED': 'bg-soft-info text-info',
    'ACTIVE': 'bg-soft-success text-success',
    'REJECTED': 'bg-soft-danger text-danger',
    'CANCELLED': 'bg-soft-secondary text-secondary'
};

function getBeneficiaryStatusBadge(status) {
    return getStatusBadge(beneficiaryStatusMap, status);
}

const standingOrderStatusMap = {
    'INITIATED':          'bg-soft-primary text-primary',
    'PARTIALLY_APPROVED': 'bg-soft-info text-info',
    'ACTIVE':             'bg-soft-success text-success',
    'RETRYING':           'bg-soft-warning text-dark',
    'PAUSED':             'bg-soft-secondary text-secondary',
    'CANCELLED':          'bg-soft-secondary text-secondary',
    'REJECTED':           'bg-soft-danger text-danger',
    'COMPLETED':          'bg-soft-dark text-dark',
    'ERROR':              'bg-soft-danger text-danger'
};

function getStandingOrderStatusBadge(status) {
    return getStatusBadge(standingOrderStatusMap, status);
}

// Back-office review workflow statuses (telegraphic transfers) — one map so the list and details pages
// colour AND label the same status identically. Custom labels (not the raw enum) so the two-step
// maker-checker reads like the client's tiered flow and "Processed" means the wire has gone out on SWIFT:
//   PENDING_APPROVAL → "Partially Approved" (officer did the first of two approvals)
//   APPROVED         → "Approved"           (supervisor authorised; awaiting SWIFT processing)
//   SETTLED          → "Processed"          (settled/sent on SWIFT — the terminal done state)
const backOfficeReviewStatusDisplay = {
    'PENDING_PROCESSING':    {label: 'Pending Review',     badge: 'bg-soft-warning text-warning'},
    'PENDING_APPROVAL':      {label: 'Partially Approved', badge: 'bg-soft-info text-info'},
    'PENDING_CLIENT_ACTION': {label: 'Action Required',    badge: 'bg-soft-warning text-warning'},
    'APPROVED':              {label: 'Approved',           badge: 'bg-soft-info text-info'},
    'SETTLED':               {label: 'Processed',          badge: 'bg-soft-success text-success'},
    'REJECTED':              {label: 'Rejected',           badge: 'bg-soft-danger text-danger'}
};

function getBackOfficeReviewStatusBadge(status) {
    var display = backOfficeReviewStatusDisplay[status]
        || {label: (status || '- - -').replaceAll('_', ' '), badge: 'bg-soft-secondary text-secondary'};
    return '<span class="badge ' + display.badge + '">'
        + $('<span>').text(display.label).html() + '</span>';
}

function getDisplayText(text) {

    return !isNullOrUndefined(text) ? text.replace(/_/g, ' ') : '- - -';
}

function getFlagByCurrency(currencyCode) {
    const currencyCountryMap = {
        USD: "us", // United States Dollar
        EUR: "eu", // Euro
        GBP: "gb", // British Pound
        JPY: "jp", // Japanese Yen
        YEN: "jp", // Japanese Yen
        AUD: "au", // Australian Dollar
        CAD: "ca", // Canadian Dollar
        CHF: "ch", // Swiss Franc
        ZWL: "zw", // Zimbabwean Dollar
        ZAR: "za", // South African Rand
        CNY: "cn", // Chinese Yuan
        INR: "in", // Indian Rupee
        BWP: "bw", // Botswana Pula
    };

    // Base path to the flags
    const basePath = "vendor/flag-icon-css/flags/4x3/";

    // Retrieve the country code from the map
    const countryCode = currencyCountryMap[currencyCode];

    // If the currency code is not found, return default zim path
    if (!countryCode) {
        return "vendor/flag-icon-css/flags/4x3/zw.svg";
    }

    // Construct and return the full path to the flag
    return `${basePath}${countryCode}.svg`;
}

function toTitleCase(text) {

    text = getDisplayText(text);
    return text.toLowerCase().split(' ').map(word => {
        return word.charAt(0).toUpperCase() + word.slice(1);
    }).join(' ');
}

// Acronyms that toTitleCase would wrongly render as words (e.g. "RTGS" -> "Rtgs").
// Mirrors the list in WebUtil.getDisplayText — change BOTH or emails and screens disagree.
const TRANSACTION_TYPE_ACRONYMS = ['RTGS', 'ZIPIT', 'STP', 'ZIMRA'];

// Humanise an enum-ish value ("ZIPIT_TRANSFER" -> "ZIPIT Transfer"): underscores to spaces,
// title-cased, with known acronyms (RTGS, ZIPIT, STP) kept uppercase.
function humanizeWithAcronyms(value) {
    let label = toTitleCase(`${value || ''}`.replaceAll('_', ' ').trim());
    TRANSACTION_TYPE_ACRONYMS.forEach(acronym => {
        label = label.replace(new RegExp(`\\b${acronym}\\b`, 'gi'), acronym);
    });
    return label;
}

// Build a display label for a transaction type ("<extendedType> <type>") — underscores
// humanised and title-cased for readability (OWN_ACCOUNT -> "Own Account"), but with
// known acronyms kept uppercase so RTGS stays "RTGS Transfer".
function formatTransactionType(extendedType, type) {
    return humanizeWithAcronyms(`${extendedType || ''} ${type || ''}`);
}

// What a telegraphic transfer supporting document is, as labelled by the client. The single source of
// truth for these labels: the wizard builds its picker from this list, and both the client and the
// back-office details pages read the label back from it. Title-casing the raw enum instead would give
// "Bill Of Entry" and "Rbz Declaration" — these are the names International Banking actually uses.
const TELEGRAPHIC_DOCUMENT_TYPES = [
    {value: 'INVOICE', label: 'Invoice'},
    {value: 'BILL_OF_ENTRY', label: 'Bill of Entry'},
    {value: 'RBZ_DECLARATION', label: 'RBZ Declaration'},
    {value: 'EXCHANGE_CONTROL_APPROVAL', label: 'Prior Exchange Control Approval'},
    {value: 'OTHER', label: 'Other'}
];

/** Label for a stored document type; null/unknown values render as nothing (the label is optional).
 *  SWIFT_MESSAGE is back-office-only (the settlement proof) — labelled here for display but deliberately
 *  kept out of TELEGRAPHIC_DOCUMENT_TYPES so it never appears in the client's own label picker. */
function telegraphicDocumentTypeLabel(value) {
    if (isNullOrUndefined(value) || value === '') {
        return '';
    }
    if (value === 'SWIFT_MESSAGE') {
        return 'SWIFT Message';
    }
    const match = TELEGRAPHIC_DOCUMENT_TYPES.find(type => type.value === value);
    return match ? match.label : getDisplayText(value);
}

function getStatementAmountDisplay(amount, type) {
    const formattedAmount = formatAmount(amount);
    if (formattedAmount === '---') {
        return '<span class="badge badge-dark">---</span>'
    }

    if (type === 'DEPOSIT') {
        type = 'CR'
    } else if (type === 'WITHDRAWAL') {
        type = 'DR'
    }

    if (!isNullOrUndefined(type) && (type === 'CR' || type === 'B2W')) {
        return `<span class="badge badge-success">${formattedAmount} - ${type}</span>`
    } else {
        return `<span class="badge badge-warning">${formattedAmount} - ${type}</span>`
    }
}

function addUrlQueryParam(key, value) {
    const url = new URL(window.location.href);
    url.searchParams.set(key, value);
    window.history.pushState({path: url.href}, '', url.href);
}

function removeUrlQueryParam(key) {
    let url = new URL(window.location.href);
    url.searchParams.delete(key);
    window.history.pushState({path: url.href}, '', url.href);
}

function clearQueryParams() {
    window.history.pushState(null, null, window.location.pathname);
}

function removeNullAndEmptyField(data) {
    return Object.fromEntries(Object.entries(data).filter(([_, v]) => v != null));
}

function capitalizeFirstLetter(string) {

    if (!isNullOrUndefined(string)) {
        return string.charAt(0).toUpperCase() + string.slice(1).toLowerCase();
    }

    return string;
}

function disableFormSubmit(shouldDisable, buttonElement) {
    if (!isNullOrUndefined(shouldDisable) && !isNullOrUndefined(buttonElement)) {
        if (shouldDisable === true) {
            buttonElement.addClass('disabled');
            // Store html() not text(): action buttons carry icon markup (<i class="bi-...">)
            // that a text-only restore would silently strip on re-enable.
            // Capture the label ONCE. A second disable before the matching re-enable would
            // otherwise record "Processing..." as the original and bake it in permanently — the
            // button keeps that label for the rest of the page's life, with nothing to restore.
            if (isNullOrUndefined(buttonElement.attr('data-original-text'))) {
                buttonElement.attr('data-original-text', buttonElement.html());
            }
            // Spinner + the button's OWN label, not the word "Processing...". Replacing the whole
            // content dropped the icon and swapped the text, so a button read as going blank and
            // changing width at the moment the operator was waiting to find out whether their click
            // had registered — on a soft button, whose disabled state is already low-contrast, that
            // reads as nothing happened. Keeping the label means the button still says what it is
            // doing, and the spinner says it is busy doing it.
            const busyLabel = buttonElement.text().trim();
            buttonElement.html('<span class="spinner-border spinner-border-sm me-1" role="status"'
                + ' aria-hidden="true"></span>' + escapeHtml(busyLabel));
        } else {
            let text = buttonElement.attr('data-original-text');
            text = isNullOrUndefined(text) ? 'Save' : text;
            buttonElement.html(text);
            buttonElement.removeClass('disabled');
            buttonElement.removeAttr('data-original-text');
        }
    }
}

function displayAlert(message, alertType, alertContainer) {

    if (!isNullOrUndefined(message) && !isNullOrUndefined(alertType)
        && !isNullOrUndefined(alertContainer)) {

        let alertClass;
        switch (alertType) {
            case 'primary':
                alertClass = 'alert-primary';
                break;
            case 'success':
                alertClass = 'alert-success';
                break;
            case 'danger':
                alertClass = 'alert-danger';
                break;
            case 'warning':
                alertClass = 'alert-warning';
                break;
            default:
                alertClass = 'alert-info';

        }

        alertContainer.html(`<div class="alert ${alertClass} alert-dismissible fade show text-center" role="alert">
                <p class="mb-0">${message}</p>
                <button type="button" class="close" data-dismiss="alert" aria-label="Close">
                    <span aria-hidden="true">&times;</span>
                </button>
            </div>`);
    }
}

function getExportOptions() {
    return {
        columns: ':visible',
        format: {
            header: function (data, column, row) {
                return data.replace(/<div.*?>.*?<\/div>/ig, '').replace(/<[^>]*>?/gm, '');
            }
        }
    };
}

function displayToaster(heading, message, toastType) {

    if (isNullOrUndefined(message) && toastType === 'error') {
        message = 'There was a problem processing your request, please try again later';
    }

    if (isNullOrUndefined(heading) || isNullOrUndefined(toastType)) {
        return;
    }

    const appToastElement = document.getElementById('appToast');
    if (!appToastElement) {
        console.warn('Toast element not found. Message:', heading, message);
        return;
    }

    // Icon-forward soft toast: a coloured leading icon + a tinted background per type,
    // instead of a solid colour slab. Tints/icon colours are theme-aware (styled in custom.css).
    // Own `app-toast-*` classes (styled in custom.css) — NOT the theme's translucent bg-soft-*,
    // which made the toast look like frosted glass with the page showing through.
    const TOAST_TYPES = {
        success: {cls: 'app-toast-success', icon: 'bi-check-circle-fill'},
        info:    {cls: 'app-toast-info',    icon: 'bi-info-circle-fill'},
        warning: {cls: 'app-toast-warning', icon: 'bi-exclamation-triangle-fill'},
        error:   {cls: 'app-toast-danger',  icon: 'bi-x-circle-fill'}
    };
    const type = TOAST_TYPES[toastType];
    if (!type) {
        console.log(`Invalid toast type ${toastType}`);
        return;
    }

    appToastElement.querySelector('.toast-title').textContent = heading;
    const messageElement = appToastElement.querySelector('.toast-message');
    messageElement.textContent = isNullOrUndefined(message) ? '' : message;
    messageElement.classList.toggle('d-none', isNullOrUndefined(message));

    appToastElement.querySelector('.app-toast-icon').className =
        'app-toast-icon bi flex-shrink-0 ' + type.icon;

    appToastElement.classList.remove('app-toast-success', 'app-toast-info', 'app-toast-warning', 'app-toast-danger');
    appToastElement.classList.add(type.cls);

    // Restart the slide-in + progress-bar CSS animations on every toast (the element is reused,
    // so the animation must be re-triggered: drop the class, force a reflow, re-add it).
    appToastElement.classList.remove('app-toast-animate');
    void appToastElement.offsetWidth;
    appToastElement.classList.add('app-toast-animate');

    // animation:false — Bootstrap's fade-in leaves the toast stuck at opacity 0 when the
    // transitionend never fires (reduced-motion / suppressed transitions); showing instantly
    // matches the previous toast and is robust everywhere.
    bootstrap.Toast.getOrCreateInstance(appToastElement, {autohide: true, delay: 5000, animation: false}).show();
}

/**
 * Resolves the login URL to land on after an AJAX 401. Only the SERVER knows why the session
 * ended — a timeout, a sign-out in another tab and a concurrent-login eviction all carry
 * different banners — so the reason-specific URL comes in the 401 body's `redirect` field
 * (AjaxAwareAuthenticationEntryPoint and the session strategies all write it). Never assume
 * the reason client-side: guessing "used on another device" for a plain sign-out reads as a
 * security incident that never happened.
 *
 * @param {XMLHttpRequest} xhr - The 401 response
 * @returns {string} The login URL to navigate to
 */
function loginRedirectUrl(xhr) {
    try {
        const redirect = JSON.parse(xhr.responseText).redirect;
        // Accept only our own login page — a 401 minted by a proxy/gateway is not a navigation authority
        if (typeof redirect === 'string' && redirect.startsWith('/auth/login')) {
            return redirect;
        }
    } catch (e) {
        // No JSON body — fall through to the neutral banner
    }
    return '/auth/login?error=unauth';
}

/**
 * Extracts a safe, user-friendly error message from an AJAX error response.
 * Prevents raw HTML/stack traces from being displayed to users.
 *
 * @param {XMLHttpRequest} xhr - The XMLHttpRequest object from the error callback
 * @param {string} defaultMessage - Fallback message if no specific error can be extracted
 * @returns {string} A safe error message to display to the user
 */
function getSafeErrorMessage(xhr, defaultMessage = 'We are unable to process the request at the moment, please try again later.') {
    // Debug logging (truncate responseText to avoid flooding console)
    console.debug('AJAX Error:', {
        status: xhr.status,
        statusText: xhr.statusText,
        url: xhr.responseURL || 'unknown',
        responsePreview: xhr.responseText?.substring(0, 200)
    });

    // Handle 401 - redirect to login, letting the server say WHY the session ended
    if (xhr.status === 401) {
        console.debug('Session ended, redirecting to login');
        window.location.href = loginRedirectUrl(xhr);
        return 'Session expired. Redirecting to login...';
    }

    // Try to parse JSON response (Spring Boot returns JSON errors)
    try {
        const response = JSON.parse(xhr.responseText);
        if (response.responseDescription) {
            return response.responseDescription;
        }
        if (response.message) {
            return response.message;
        }
        if (response.error) {
            return response.error;
        }
        // Handle validation errors array (MethodArgumentNotValidException, ConstraintViolationException)
        if (response.errors && Array.isArray(response.errors) && response.errors.length > 0) {
            return response.errors.join('. ');
        }
    } catch (e) {
        // Not JSON. core's DefaultExceptionHandler returns ValidationException.getMessage() and
        // TransactionNotSupportedException.getMessage() as plain-text bodies, so service-layer
        // rejects ("No changes detected", "Insufficient funds", etc.) land here. Pass them through
        // when the body looks like a human message; skip HTML error pages (gateway/proxy 502/503)
        // and fall through to the status-code map.
        const body = (xhr.responseText || '').trim();
        const looksLikeHtml = body.startsWith('<');
        if (body && !looksLikeHtml && body.length <= 500) {
            return body;
        }
        console.debug('Response is not JSON, using status-based message');
    }

    // Handle specific HTTP status codes with user-friendly messages
    switch (xhr.status) {
        case 0:
            return 'Unable to connect to server. Please check your internet connection.';
        case 400:
            return 'Invalid request. Please check your input and try again.';
        case 403:
            return 'You do not have permission to perform this action.';
        case 404:
            return 'The requested resource was not found.';
        case 408:
            return 'Request timed out. Please try again.';
        case 409:
            return 'This action conflicts with the current state. Please refresh and try again.';
        case 422:
            return 'The submitted data is invalid. Please check and try again.';
        case 429:
            return 'Too many requests. Please wait a moment and try again.';
        case 500:
            return 'Server error. Please try again later.';
        case 502:
        case 503:
        case 504:
            return 'Service temporarily unavailable. Please try again later.';
        default:
            return defaultMessage;
    }
}

// Returns the upper-case initials for a person's name. Used by the avatar-circle pattern
// throughout the project — keep here so both client and back-office controllers share it.
function initials(name) {
    if (!name) return '?';
    const parts = name.trim().split(/\s+/);
    let i = parts[0].charAt(0);
    if (parts.length > 1) i += parts[parts.length - 1].charAt(0);
    return i.toUpperCase();
}

// Approver pill: an avatar circle (initials) + the person's name. Shared by the back-office tier
// config and the client approval stepper so the chip styling lives in one place. Optional `status`
// ("APPROVED" / "REJECTED" / "PENDING") tints the avatar and appends a state icon so you can see
// at a glance who has signed off; omit it for a plain (pending-style) chip.
// NOTE: bg-soft-* goes on the avatar itself — avatar-soft-* only tints the inner initials and
// leaves the circle white.
function approverChip(name, status) {
    var avatarTint = status === 'APPROVED' ? 'bg-soft-success text-success'
            : status === 'REJECTED' ? 'bg-soft-danger text-danger'
            : 'bg-soft-info text-info';
    var $chip = $('<span class="d-inline-flex align-items-center bg-light rounded-pill ps-1 pe-2 py-1"/>')
            .append($('<span class="avatar avatar-circle avatar-xss me-2"/>').addClass(avatarTint)
                    .append($('<span class="avatar-initials"/>').text(initials(name))))
            .append($('<span class="small text-dark"/>').text(name));
    if (status === 'APPROVED') {
        $chip.append($('<i class="bi-check-circle-fill text-success ms-1"/>').attr('title', 'Approved'));
    } else if (status === 'REJECTED') {
        $chip.append($('<i class="bi-x-circle-fill text-danger ms-1"/>').attr('title', 'Rejected'));
    }
    return $chip;
}

function toggleElementsVisibility(elementIds, showHidden = false) {
    if (!Array.isArray(elementIds)) {
        console.error("Element IDs must be provided as an array.");
        return;
    }

    elementIds.forEach(function (elementId) {
        toggleElementVisibility(elementId, showHidden);
    });
}

function toggleElementVisibility(elementId, showHidden = false) {
    const element = $('#' + elementId);
    if (!element.length) {
        console.error("Element with ID " + elementId + " not found.");
        return;
    }

    if (showHidden) {
        manageElementClass(element, 'd-none')
    } else {
        manageElementClass(element, 'd-none', true)
    }
}


function manageElementClass(element, className, addClass = false) {
    if (!element.length) {
        console.error("Invalid element provided:  " + element);
        return;
    }

    if (isNullOrUndefined(className)) {
        console.error("Invalid class name provided " + className);
    }


    if (addClass) {
        if (!element.hasClass(className)) {
            element.addClass(className);
        }
    } else {
        element.removeClass(className);
    }
}

function isElementVisible(id) {
    return !$('#' + id).hasClass('d-none');
}

function toggleProperty(elementId, propertyName, propertyValue = '', addProperty = false) {
    const element = document.getElementById(elementId);

    if (element) {
        if (addProperty) {
            if (element.hasAttribute(propertyName)) {
                element.removeAttribute(propertyName);
            }
            element.setAttribute(propertyName, propertyValue);
        } else if (element.hasAttribute(propertyName)) {
            element.removeAttribute(propertyName);
        }
    }
}

function debounce(func, wait) {
    let timeout;
    return function() {
        const context = this, args = arguments;
        clearTimeout(timeout);
        timeout = setTimeout(() => func.apply(context, args), wait);
    };
}

function throttle(fn, limit) {
    let inThrottle;
    return function(...args) {
        if (!inThrottle) {
            fn.apply(this, args);
            inThrottle = true;
            setTimeout(() => inThrottle = false, limit);
        }
    };
}

function isSuccessfulResponse(response) {
    if (isNullOrUndefined(response) || isNullOrUndefined(response.responseCode)) {
        return false;
    }

    return response.responseCode === "00" || response.responseCode === "000";
}

/**
 * Tells the operator what actually happened to a back office client change: it waits for a second
 * officer, or — when dual control is switched off — it has already been applied, or it was refused.
 * The server decides which, so every screen that captures a change reports it the same way here
 * rather than each guessing, and none of them has to know which mode the bank is running in.
 *
 * The third case is the one worth being careful about. The capture endpoints answer a refusal
 * (unauthorised, over the pending limit, an invalid client) as a 200 carrying a failure CODE, not as
 * an HTTP error — so treating "not 003" as success would tell the operator a user was added while
 * the request was quietly rejected, and they would only find out when the person could not log in.
 * Anything that is neither applied nor queued is an error, and says so.
 *
 * @param response    the ActionResponseDto the capture endpoint returned
 * @param appliedNote what to say when the change took effect immediately
 * @returns {boolean} true only when the change is now in force — callers that navigate somewhere the
 *                    change must already have taken effect should gate on this
 */
function displayChangeOutcome(response, appliedNote) {
    if (isResponseCode(response, "003")) {
        displayToaster('Submitted for approval',
            'The change takes effect once another user approves it', 'success');
        return false;
    }
    if (isSuccessfulResponse(response)) {
        displayToaster('Request processed', appliedNote, 'success');
        return true;
    }

    const message = isNullOrUndefined(response) || !response.responseDescription
        ? 'The change was not accepted. Please try again.'
        : response.responseDescription;
    displayToaster('Request failed', message, 'error');
    return false;
}

/**
 * Did an approval leave the transfer in flight rather than finished? The approve endpoints answer with the
 * transaction itself, and a transfer whose outcome the upstream has not yet given (a wallet leg awaiting
 * confirmation, a ZIPIT the switch has not settled) comes back with status PROCESSING and an in-flight code.
 * The code is not the test — it differs by rail and can be absent — the status is. Such a transfer has NOT
 * failed: telling the approver it did invites them to send it again.
 */
function isStillProcessingResponse(response) {
    return !isNullOrUndefined(response) && response.status === 'PROCESSING';
}

/**
 * What the transaction detail pages call the thing just approved. Both detail pages (client and back
 * office) serve transfers AND utility payments from one template, which sets transactionIsPayment;
 * without this an approved tax payment is announced as "Your transfer was successful!".
 */
function transactionNoun() {
    return (typeof transactionIsPayment !== 'undefined' && transactionIsPayment) ? 'payment' : 'transfer';
}

/**
 * What a person is told when the outcome is not known yet (isStillProcessingResponse): the ONE sentence
 * the detail pages also show as the Response Description while the row is held. Pass the noun on a page
 * that knows it; the detail pages leave it out and read it off the transaction.
 */
function stillProcessingMessage(noun) {
    return `Your ${noun || transactionNoun()} is still being processed, so there is no need to pay again. `
        + 'Its status will be updated once it is complete. If you need help, contact the bank.';
}

function isResponseCode(response, responseCode) {
    if (isNullOrUndefined(response) || isNullOrUndefined(response.responseCode)) {
        return false;
    }

    return responseCode === response.responseCode;
}

function getDefaultDatatableOptions() {
    return {
        dom: 'Bfrtip',
        buttons: [
            {
                extend: 'copy',
                className: 'd-none'
            },
            {
                extend: 'excel',
                className: 'd-none'
            },
            {
                extend: 'csv',
                className: 'd-none'
            },
            {
                extend: 'pdf',
                className: 'd-none'
            },
            {
                extend: 'print',
                className: 'd-none'
            },
        ],
        order: [],
        isResponsive: false,
        isShowPaging: false,
        pageLength: 10,
        search: "#datatableSearch",
        entries: "#datatableEntries",
        language: {
            zeroRecords: `<div class="text-center p-4">
                <img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">
                <img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">
                <p class="mb-0">No matches found</p>
            </div>`,
            emptyTable: `<div class="text-center p-4">
                <img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">
                <img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">
                <p class="mb-0">Nothing to show yet</p>
            </div>`,
            loadingRecords: `<div class="text-center p-4">
                <div class="spinner-grow" style="width: 6rem; height: 6rem;" role="status">
                  <span class="visually-hidden">Loading...</span>
                </div>
            </div>`
        },
        destroy: true
    };
}

function truncateString(text, maxLength) {
    if (typeof text !== 'string' || (typeof maxLength !== 'number' || maxLength < 0)) {
        return "";
    }
    return text.length > maxLength ? text.substring(0, maxLength) + '..' : text;
}

// ALWAYS pass user-entered data (beneficiary names, aliases, narrations) through this
// before concatenating into an HTML string handed to .html() — raw interpolation is a
// stored-XSS hole. Not needed when rendering via .text().
function escapeHtml(text) {
    if (!text) return '';
    const div = document.createElement('div');
    div.appendChild(document.createTextNode(text));
    // Text-node serialisation escapes & < > only. Callers also drop the result into quoted
    // attributes (data-*, aria-label, title), where an unescaped quote closes the attribute and
    // lets the value inject its own — so both quote characters are escaped as well.
    return div.innerHTML.replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}

function dateFilterDisplayCallBack(
    start, end) {
    $(`#js-daterangepicker-predefined .js-daterangepicker-predefined-preview`).html(start.format('MMM D') + ' - ' + end.format('MMM D, YYYY'));
}

function areInputsValid(inputArray) {
    return inputArray.every(inputId => {
        const input = $(inputId)[0];
        return !(input.required && !input.value.trim()) && input.checkValidity();
    });
}

/**
 * Direction-aware callbacks for an HSStepForm wizard.
 *
 * HSStepForm (Front theme, v3.0.1) fires onPrevStep only for [data-hs-step-form-prev-options]
 * buttons. The progress stepper's items are NEXT links (so the plugin can validate the steps in
 * between on a forward jump), so a jump BACK through the stepper fires onNextStep and never
 * onPrevStep, and whatever the wizard resets on the way back (its "I confirm the details" tick, an
 * authorization panel) silently survives the edit. Our progress bars are `step-progress-static`
 * (pointer-events: none), so today that jump is only ever PROGRAMMATIC — a page's "Back to Details"
 * recovery button clicking a stepper link — but the wrapper makes the wizard correct either way.
 *
 * Wrap the plugin options with this. Forward moves and explicit Back buttons behave exactly as
 * before; a backward stepper jump now runs the wizard's onPrevStep FIRST, then its onNextStep
 * (which already ran for it). Direction is read from the step that has just become active, so
 * the wrapper needs nothing beyond the stepsSelector the form already declares.
 *
 *   new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
 *       validator: ..., finish: ..., onNextStep: ..., onPrevStep: ...
 *   }));
 */
function stepFormDirectionAware(formSelector, options) {
    const form = document.querySelector(formSelector);
    const declared = form && form.hasAttribute('data-hs-step-form-options')
        ? JSON.parse(form.getAttribute('data-hs-step-form-options')) : {};
    const stepsSelector = options.stepsSelector || declared.stepsSelector;
    const onNextStep = options.onNextStep || function () {};
    const onPrevStep = options.onPrevStep || function () {};

    function activeStepIndex() {
        const steps = stepsSelector ? document.querySelector(stepsSelector) : null;
        return steps ? Array.from(steps.children).findIndex(step => step.classList.contains('active')) : -1;
    }

    // Refreshed on every callback. A forward jump the plugin blocks on validation moves .active to
    // the failing earlier step and returns BEFORE onNextStep, so lastIndex can go stale there; the
    // next genuine forward move may then read as backward and run onPrevStep once more — a spurious
    // reset of acceptances on a step the user is leaving anyway, so left as is.
    let lastIndex = activeStepIndex();

    return Object.assign({}, options, {
        onNextStep: function () {
            const index = activeStepIndex();
            const backward = lastIndex >= 0 && index >= 0 && index < lastIndex;
            lastIndex = index;
            if (backward) {
                onPrevStep.apply(this, arguments);
            }
            return onNextStep.apply(this, arguments);
        },
        onPrevStep: function () {
            lastIndex = activeStepIndex();
            return onPrevStep.apply(this, arguments);
        }
    });
}

function initializeOtpEvents(containerSelector, hiddenInputSelector, helperTextId) {
    containerSelector = containerSelector || '#otp-input';
    hiddenInputSelector = hiddenInputSelector || 'input[name=authCodeInput]';
    helperTextId = helperTextId || 'authInputText';
    const inputs = document.querySelectorAll(containerSelector + " input");
    for (let i = 0; i < inputs.length; i++) {
        const input = inputs[i];

        input.addEventListener("input", function () {
            // handling normal input
            if (input.value.length === 1 && i + 1 < inputs.length) {
                inputs[i + 1].focus();
            }

            // if a value is pasted, put each character to each of the next input
            if (input.value.length > 1) {
                // sanitise input
                if (isNaN(input.value)) {
                    input.value = "";
                    updateInput();
                    return;
                }

                // split characters to array
                const chars = input.value.split('');

                for (let pos = 0; pos < chars.length; pos++) {
                    // if length exceeded the number of inputs, stop
                    if (pos + i >= inputs.length) break;

                    // paste value
                    let targetInput = inputs[pos + i];
                    targetInput.value = chars[pos];
                }

                // focus the input next to the last pasted character
                let focus_index = Math.min(inputs.length - 1, i + chars.length);
                inputs[focus_index].focus();
            }
            updateInput();
        });

        input.addEventListener("keydown", function (e) {
            // backspace button
            if (e.keyCode === 8 && input.value === '' && i !== 0) {
                // shift next values towards the left
                for (let pos = i; pos < inputs.length - 1; pos++) {
                    inputs[pos].value = inputs[pos + 1].value;
                }

                // clear previous box and focus on it
                inputs[i - 1].value = '';
                inputs[i - 1].focus();
                updateInput();
                return;
            }

            // delete button
            if (e.keyCode === 46 && i !== inputs.length - 1) {
                // shift next values towards the left
                for (let pos = i; pos < inputs.length - 1; pos++) {
                    inputs[pos].value = inputs[pos + 1].value;
                }

                // clear the last box
                inputs[inputs.length - 1].value = '';
                input.select();
                e.preventDefault();
                updateInput();
                return;
            }

            // left button
            if (e.keyCode === 37) {
                if (i > 0) {
                    e.preventDefault();
                    inputs[i - 1].focus();
                    inputs[i - 1].select();
                }
                return;
            }

            // right button
            if (e.keyCode === 39) {
                if (i + 1 < inputs.length) {
                    e.preventDefault();
                    inputs[i + 1].focus();
                    inputs[i + 1].select();
                }
            }
        });
    }

    function updateInput() {

        var codeInput = document.querySelector(hiddenInputSelector);
        if (codeInput) {
            codeInput.value = Array.from(inputs).reduce(
                function (otp, input) {
                    otp += (input.value.length) ? input.value : ' ';
                    return otp;
                }, "");
        }

        const hasValue = Array.from(inputs).some(input => input.value.length > 0);

        const authInputTextSpan = document.getElementById(helperTextId);

        if (hasValue && authInputTextSpan) {
            authInputTextSpan.textContent = "";
        }
    }
}

function initializeCsrf() {
    const csrfToken = $("meta[name='_csrf']").attr("content");
    const csrfHeader = $("meta[name='_csrf_header']").attr("content");

    $(document).ajaxSend(function (e, xhr, options) {
        xhr.setRequestHeader(csrfHeader, csrfToken);
    });
}

/**
 * Wires the shared terms-acceptance modal (fragments/terms-modal.html) used by
 * every landing page served at "/" — the terms interceptor redirects
 * non-accepted users there. Shows the modal when terms are outstanding and
 * binds accept (POST + toast) / decline (logout).
 */
function initializeTermsAcceptance(termsAccepted) {
    if (termsAccepted) return;

    $('#termsModal').modal('show');

    $('#acceptTermsBtn').click(function () {
        $.ajax({
            type: 'POST',
            url: '/api/user/acceptTerms',
            success: function () {
                displayToaster('Request processed', 'You have successfully accepted terms and conditions', 'success');
                $('#termsModal').modal('hide');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'We have failed to process request');
                displayToaster('Request failed', message, 'error');
            }
        });
    });

    $('#declineTermsBtn').click(function () {
        logout();
    });
}

function logout() {
    $.ajax({
        type: 'POST',
        url: '/auth/logout',
        success: function () {
            window.location.href = "/auth/login";
        },
        error: function () {
            reloadPage();
        }
    });
}

function reloadPage(waitPeriod = 4000) {
    setTimeout(function () {
        location.reload();
    }, waitPeriod);
}

function redirectToUrl(url, waitPeriod = 4000) {
    setTimeout(function () {
        window.location.href = url;
    }, waitPeriod);
}

function resetOtpInputFields() {
    const inputs = document.querySelectorAll("#otp-input input");
    inputs.forEach(input => input.value = ''); // Clear all inputs
    if (inputs.length > 0) {
        inputs[0].focus(); // Focus on the first input
    }
}

function confirmationPrompt(callBackFunc, confirmationTitle, confirmationMessage) {

    if (!isNullOrUndefined(confirmationTitle)) {
        $('#confirmationTitle').text(confirmationTitle);
    }

    if (!isNullOrUndefined(confirmationMessage)) {
        $('#confirmMessage').text(confirmationMessage);
    }

    let confirmBtn = $('#confirmBtn');
    let dialogElement = document.getElementById('confirmationDialog');

    // Drive the modal via the native Bootstrap 5 API. The jQuery `.modal()` bridge is unreliable
    // across pages (it silently no-ops on some back-office layouts), whereas bootstrap.Modal is
    // available wherever Bootstrap is loaded; fall back to jQuery only if it somehow isn't.
    let useNative = window.bootstrap && window.bootstrap.Modal && dialogElement;
    let modal = useNative ? bootstrap.Modal.getOrCreateInstance(dialogElement) : null;

    confirmBtn.off('click');
    if (modal) {
        modal.show();
    } else {
        $('#confirmationDialog').modal('show');
    }

    confirmBtn.click(function () {
        callBackFunc();
        if (modal) {
            modal.hide();
        } else {
            $('#confirmationDialog').modal('hide');
        }
    });
}

/**
 * Stamp each body cell of a list table with its column header text as data-label
 * and mark the table `.mobile-cards`, so custom.css can reflow the rows into
 * labelled cards on phones (no per-page markup needed). Runs after every draw.
 */
function applyMobileCardLabels(selector) {
    const table = document.querySelector(selector);
    if (!table) return;
    table.classList.add('mobile-cards');
    const headers = Array.from(table.querySelectorAll('thead th')).map(th => th.textContent.trim());
    table.querySelectorAll('tbody tr').forEach(tr => {
        const cells = tr.querySelectorAll('td');
        if (cells.length <= 1) return; // skip the empty / loading state row (single spanning cell)
        cells.forEach((td, i) => {
            if (headers[i]) td.setAttribute('data-label', headers[i]);
        });
    });
}

/**
 * Initialize a server-side paginated DataTable
 * @param {string} selector - jQuery selector for the table (e.g., '#corporatesDataTable')
 * @param {string} url - API endpoint URL
 * @param {Array} columns - DataTables column definitions
 * @param {Object} options - Additional options (optional)
 * @param {Function} options.extraData - Optional callback returning extra query params (e.g., filters)
 * @returns {DataTable} The initialized DataTable instance
 */
function initServerSideDataTable(selector, url, columns, options = {}) {
    const { extraData, drawCallback: pageDrawCallback, ...restOptions } = options;

    const defaultOptions = {
        processing: true,
        serverSide: true,
        destroy: true,
        drawCallback: function (settings) {
            applyMobileCardLabels(selector);
            if (typeof pageDrawCallback === 'function') {
                pageDrawCallback.call(this, settings);
            }
        },
        ajax: {
            url: url,
            type: "GET",
            // Supplying our own error handler bypasses DataTables' internal one — and with it the
            // blocking "DataTables warning" alert(). getSafeErrorMessage owns the 401 → login
            // redirect; anything else surfaces as the standard toast. DataTables no longer hides
            // the processing spinner for us on this path, so do it here.
            error: function (xhr) {
                $(selector + '_processing').css('display', 'none');
                const message = getSafeErrorMessage(xhr, 'Unable to load this list right now, please try again later.');
                if (xhr.status !== 401) {
                    displayToaster('Request failed', message, 'error');
                }
            },
            data: function (d) {
                const params = {
                    draw: d.draw,
                    start: d.start,
                    length: d.length,
                    search: d.search.value
                };
                // Merge extra data from callback if provided
                if (typeof extraData === 'function') {
                    const extra = extraData();
                    Object.keys(extra).forEach(key => {
                        if (extra[key] !== null && extra[key] !== undefined && extra[key] !== '') {
                            params[key] = extra[key];
                        }
                    });
                }
                return params;
            }
        },
        pageLength: 10,
        searching: true,
        order: [],
        search: "#datatableSearch",
        entries: "#datatableEntries",
        searchDelay: 400,
        language: {
            zeroRecords: '<div class="text-center p-4">' +
                '<img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">' +
                '<img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">' +
                '<p class="mb-0">No matches found</p></div>',
            emptyTable: '<div class="text-center p-4">' +
                '<img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">' +
                '<img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">' +
                '<p class="mb-0">Nothing to show yet</p></div>',
            processing: '<div class="spinner-border text-primary" role="status"><span class="visually-hidden">Loading...</span></div>'
        },
        columns: columns
    };

    const mergedOptions = { ...defaultOptions, ...restOptions };

    HSCore.components.HSDatatables.init($(selector), mergedOptions);

    // HS's init returns undefined — hand callers back the DataTables API they actually need.
    // Without this, every custom filter control that reloads through the returned handle is
    // dead: unguarded callers throw, and callers guarded by `if (table)` silently never
    // re-query, so the screen keeps showing the unfiltered list as though nothing was clicked.
    return $(selector).DataTable();
}

// ============================================
// Form Validation Utilities
// ============================================

/**
 * Validates email format
 * @param {string} email - Email address to validate
 * @returns {boolean} True if valid email format
 */
function isValidEmail(email) {
    const emailRegex = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
    return emailRegex.test(email);
}

/**
 * Clears all validation error states from form fields
 */
function clearValidationErrors() {
    $('.is-invalid').removeClass('is-invalid');
    $('.invalid-feedback').text('');
}

/**
 * Shows validation error for a specific field
 * @param {string} fieldId - The ID of the input field
 * @param {string} message - Error message to display
 */
function showFieldError(fieldId, message) {
    const field = $(`#${fieldId}`);
    field.addClass('is-invalid');
    $(`#${fieldId}Error`).text(message);
}

/**
 * Displays validation errors from Spring Boot validation response
 * @param {Object} errorResponse - Error response from server
 * @param {Object} fieldMap - Optional mapping of DTO field names to HTML element IDs
 */
function displayServerValidationErrors(errorResponse, fieldMap = {}) {
    // Handle Spring validation error response format
    // Spring returns: { errors: [{ field: 'fieldName', defaultMessage: 'message' }] }
    if (errorResponse.errors && Array.isArray(errorResponse.errors)) {
        errorResponse.errors.forEach(function (error) {
            const fieldId = fieldMap[error.field] || error.field;
            showFieldError(fieldId, error.defaultMessage);
        });
    } else {
        // Try to handle simple key-value format
        Object.keys(errorResponse).forEach(function (field) {
            if (field !== 'status' && field !== 'error' && field !== 'message' && field !== 'path' && field !== 'timestamp') {
                const fieldId = fieldMap[field] || field;
                showFieldError(fieldId, errorResponse[field]);
            }
        });
    }
}

function uploadAttachment(file, ownerType, ownerId, category, options) {

    options = options || {};
    const basePath       = options.basePath       || '/api/client/attachments';
    const onProgress     = options.onProgress     || function () {};
    const deferComplete  = options.deferComplete  === true;
    // Optional client label (TT supporting documents); null for invoice / POP / KYC uploads.
    const documentType   = options.documentType   || null;

    // documentType is part of the fingerprint: re-picking the SAME file under a different label must
    // open a NEW session, not resume the one that would persist the old label.
    const fingerprint = `attach:${ownerType || ''}:${ownerId || ''}:${category}:${documentType || ''}:${file.name}:${file.size}:${file.lastModified}`;
    const stored      = localStorage.getItem(fingerprint);

    return openOrResumeSession(stored).then(function (sessionInfo) {
        if (sessionInfo.fresh) {
            localStorage.setItem(fingerprint, sessionInfo.sessionId);
        }
        return uploadAllChunks(sessionInfo).then(function () {
            if (deferComplete) {
                return { sessionId: sessionInfo.sessionId, fingerprint: fingerprint };
            }
            return finaliseSession(sessionInfo.sessionId).then(function (result) {
                localStorage.removeItem(fingerprint);
                return result;
            });
        });
    });

    function openOrResumeSession(existingSessionId) {

        if (!existingSessionId) {
            return openNewSession();
        }
        return $.ajax({
            url: `${basePath}/sessions/${existingSessionId}`,
            type: 'GET'
        }).then(function (status) {
            if (status.status !== 'OPEN') {
                localStorage.removeItem(fingerprint);
                return openNewSession();
            }
            return {
                sessionId:      existingSessionId,
                chunkSize:      Math.ceil(file.size / status.totalChunks),
                totalChunks:    status.totalChunks,
                receivedChunks: status.receivedChunks || [],
                fresh:          false
            };
        }).catch(function () {
            localStorage.removeItem(fingerprint);
            return openNewSession();
        });
    }

    function openNewSession() {
        return $.ajax({
            url:         `${basePath}/sessions`,
            type:        'POST',
            contentType: 'application/json; charset=utf-8',
            data:        JSON.stringify({
                ownerType:           ownerType,
                ownerId:             ownerId,
                category:            category,
                documentType:        documentType,
                originalFileName:    file.name,
                declaredContentType: file.type,
                totalSizeBytes:      file.size
            })
        }).then(function (response) {
            return {
                sessionId:      response.sessionId,
                chunkSize:      response.chunkSize,
                totalChunks:    response.totalChunks,
                receivedChunks: [],
                fresh:          true
            };
        });
    }

    function uploadAllChunks(sessionInfo) {

        const received = new Set(sessionInfo.receivedChunks);
        let promise    = Promise.resolve();

        for (let i = 0; i < sessionInfo.totalChunks; i++) {
            const chunkNumber = i;
            promise = promise.then(function () {
                if (received.has(chunkNumber)) {
                    onProgress(((chunkNumber + 1) / sessionInfo.totalChunks) * 100,
                        chunkNumber + 1, sessionInfo.totalChunks);
                    return;
                }
                const start = chunkNumber * sessionInfo.chunkSize;
                const end   = Math.min(start + sessionInfo.chunkSize, file.size);
                const blob  = file.slice(start, end);
                return putChunkWithRetry(sessionInfo.sessionId, chunkNumber, blob, 0).then(function () {
                    onProgress(((chunkNumber + 1) / sessionInfo.totalChunks) * 100,
                        chunkNumber + 1, sessionInfo.totalChunks);
                });
            });
        }
        return promise;
    }

    function putChunkWithRetry(sessionId, chunkNumber, blob, attempt) {
        return $.ajax({
            url:         `${basePath}/sessions/${sessionId}/chunks/${chunkNumber}`,
            type:        'PUT',
            contentType: 'application/octet-stream',
            processData: false,
            data:        blob
        }).catch(function (xhr) {
            // Retry only on transient transport failures, not 4xx validation rejections.
            const transient = xhr.status === 0 || (xhr.status >= 500 && xhr.status < 600);
            if (transient && attempt < 3) {
                return new Promise(function (resolve) {
                    setTimeout(resolve, Math.pow(2, attempt) * 500);
                }).then(function () {
                    return putChunkWithRetry(sessionId, chunkNumber, blob, attempt + 1);
                });
            }
            throw xhr;
        });
    }

    function finaliseSession(sessionId) {
        return $.ajax({
            url:  `${basePath}/sessions/${sessionId}/complete`,
            type: 'POST'
        });
    }
}

function cancelAttachmentUpload(sessionId, fingerprint, basePath) {
    basePath = basePath || '/api/client/attachments';
    return $.ajax({
        url:  `${basePath}/sessions/${sessionId}`,
        type: 'DELETE'
    }).always(function () {
        if (fingerprint) {
            localStorage.removeItem(fingerprint);
        }
    });
}

/**
 * Live "N characters remaining" counter — clearer for customers than a raw current/max ratio.
 * Add `data-char-counter="#outputId"` (pointing at a text element) plus a `maxlength` to any
 * input/textarea, then call this once after the fields are in the DOM. Reusable across the app.
 */
function initCharacterCounters(root) {
    (root || document).querySelectorAll('[data-char-counter]').forEach(function (el) {
        var max = parseInt(el.getAttribute('maxlength'), 10);
        var out = document.querySelector(el.getAttribute('data-char-counter'));
        if (!max || !out || el.dataset.counterBound) return;
        el.dataset.counterBound = '1';
        var update = function () {
            var left = max - (el.value ? el.value.length : 0);
            out.textContent = left + ' character' + (left === 1 ? '' : 's') + ' remaining';
        };
        el.addEventListener('input', update);
        update();
    });
}

// ============================================
// Copy-to-clipboard (app-wide)
// ============================================

/**
 * Copy text to the clipboard. Returns a Promise. Uses the async Clipboard API in secure
 * contexts and falls back to a hidden textarea + execCommand elsewhere. Mirrors the
 * web-console util so both apps share one copy convention.
 */
function copyToClipboard(text) {
    if (isNullOrUndefined(text)) return Promise.reject(new Error('Nothing to copy'));
    if (navigator.clipboard && window.isSecureContext) {
        return navigator.clipboard.writeText(text);
    }
    return new Promise(function (resolve, reject) {
        var ta = document.createElement('textarea');
        ta.value = text;
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.focus();
        ta.select();
        try {
            document.execCommand('copy') ? resolve() : reject(new Error('execCommand copy failed'));
        } catch (e) {
            reject(e);
        } finally {
            document.body.removeChild(ta);
        }
    });
}

// One delegated handler for every copy button anywhere on the page. Any element with
// class `copy-id-btn` and a `data-copy-value` copies that value and confirms with a toast.
$(document).on('click', '.copy-id-btn', function () {
    var value = $(this).attr('data-copy-value');
    copyToClipboard(value)
        .then(function () { displayToaster('Copied', value, 'success'); })
        .catch(function () { displayToaster('Copy failed', 'Could not copy to the clipboard', 'error'); });
});
