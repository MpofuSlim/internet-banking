/**
 * Shared rendering for the client dual-control screens — the queue list and the request details
 * page. Both must name an operation, a field and a status IDENTICALLY: a checker who reads "Add a
 * corporate user" in the queue and something else on the page it links to has to work out for
 * themselves whether they are looking at the same thing. Same split as the STP queue's
 * stp-common.js, and for the same reason.
 */

// The only approval-eligible state. Named rather than inlined so the buttons, the badge tone and the
// empty state cannot disagree about what "still open" means.
const OPEN_STATUS = 'PENDING_AUTHORIZATION';

// Approved, and then not applied. Named for the same reason as OPEN_STATUS: the attention chip, the
// filter it applies, the dashboard link and the client banner all have to mean the same state.
const FAILED_STATUS = 'FAILED';

// What a field with nothing in it renders as. Named because the comparison, the "did this change"
// test and the drop-empty-rows test all have to agree on it.
const EMPTY_VALUE = '-';

const changeRequest = {

    humanize: (value) => isNullOrUndefined(value) ? '' : String(value).replaceAll('_', ' '),

    hasText: (value) => !isNullOrUndefined(value) && String(value).trim() !== '',

    /**
     * An enum rendered as a VALUE, not as a badge. Badges keep the house all-caps humanisation, but
     * a value cell full of "VIEW TRANSACTIONS" shouts at somebody whose job is to read six of them
     * and decide — and the form the maker filled in called it "View Transactions". Applied to both
     * sides of a comparison, so it can never turn an unchanged field into a change.
     */
    humanizeValue: (value) => changeRequest.humanize(value)
        .toLowerCase()
        .replace(/(^|[\s/-])([a-z])/g, (match, before, letter) => before + letter.toUpperCase()),

    /**
     * What each operation is called on screen. The enum name humanises to shouted machine text
     * ("CREATE CORPORATE USER") and this is the first thing a checker reads — in the queue's Change
     * column and as the heading of the page they decide from. These are the words the bank uses for
     * the job, so somebody who has never seen the enum knows what they are approving. Anything
     * unmapped falls back to the humanised enum, so a new operation is legible on the day it ships
     * and merely unpolished.
     */
    OPERATION_LABELS: {
        CREATE_CORPORATE_USER: 'Add a corporate user',
        CREATE_INDIVIDUAL_CLIENT: 'Onboard an individual client',
        BULK_ONBOARD_INDIVIDUALS: 'Onboard individual clients from a file',
        BULK_ONBOARD_CORPORATES: 'Onboard corporate clients from a file',
        LINK_CLIENT_ACCOUNT: 'Link an account',
        UNLINK_CLIENT_ACCOUNT: 'Unlink an account',
        CONFIGURE_APPROVAL_TIERS: 'Set approval tiers',
        UPDATE_CLIENT_DETAILS: 'Change client details',
        CHANGE_CLIENT_STATUS: 'Change client status',
        UPDATE_USER_DETAILS: 'Change user details',
        UPDATE_USER_PERMISSIONS: 'Change user permissions',
        CHANGE_USER_STATUS: 'Change user status',
        DELETE_CORPORATE_USER: 'Delete a corporate user',
        DELETE_INDIVIDUAL_PROFILE: 'Delete an individual profile',
        CONVERT_TO_INDIVIDUAL: 'Convert to an individual client',
        GRANT_PROFILE_ACCESS: 'Grant access to another profile',
        UPDATE_PROFILE_ACCESS_PERMISSIONS: 'Change another profile’s permissions',
        CHANGE_PROFILE_ACCESS_STATUS: 'Change profile access status',
        REVOKE_PROFILE_ACCESS: 'Remove access to another profile'
    },

    operationLabel: (operation) =>
        changeRequest.OPERATION_LABELS[operation] || changeRequest.humanize(operation),

    /**
     * The checker is confirming what the maker typed, so a field is named here exactly as it was
     * named on the form they typed it into — "Mobile Number", not the wire key "msisdn". Anything
     * not listed falls back to splitting the camelCase key, which is right for the plain ones
     * (`firstName` -> "First Name") and never leaves a field unlabelled.
     */
    FIELD_LABELS: {
        msisdn: 'Mobile Number',
        userPermissions: 'Permissions',
        userRoles: 'Roles',
        authType: 'Authorization Type',
        twoFactorAuthEnabled: 'Two-Factor Auth Enabled',
        rtgsStpEnabled: 'RTGS Straight-Through Processing',
        active: 'Active',
        accountNumber: 'Account Number',
        accountName: 'Account Name'
    },

    fieldLabel: (field) => changeRequest.FIELD_LABELS[field] || field
        .replace(/([A-Z])/g, ' $1')
        .replace(/^./, first => first.toUpperCase())
        .trim(),

    /**
     * Keys the payload carries because it is a serialized DTO, not because anybody decides them.
     * Three kinds, and all three actively cost the checker something:
     *   - identity (`id`, `participantId`, …) — the record is already named in the summary, and a
     *     raw UUID row can never match a before-value so it renders as a change every time;
     *   - audit/lifecycle (`created`, `deleted`, …) — set by the system, never by the maker;
     *   - `credential` — the nested login object. It holds nothing a checker decides (attempt
     *     counters, lock flags) and its one meaningful field, the username, IS the Record line.
     *     Left in, it renders as a wall of JSON on the screen whose whole job is being readable.
     * Checked at every level, so a nested object cannot smuggle them back in.
     */
    NOISE_FIELDS: ['id', 'userId', 'linkId', 'participantId', 'clientId', 'participantName',
        'groupId', 'created', 'updated', 'deleted', 'lastLogin', 'loginAttempts', 'credential'],

    isNoise: (field) => changeRequest.NOISE_FIELDS.includes(field),

    /** Fields whose values are enum constants, and so the only ones worth humanising. */
    ENUM_FIELDS: ['status', 'authType', 'participantType', 'permissions', 'userPermissions',
        'roles', 'userRoles', 'accountType', 'currency'],

    display: (value, field) => {
        if (isNullOrUndefined(value)) {
            return EMPTY_VALUE;
        }
        const humanizeValues = changeRequest.ENUM_FIELDS.includes(field);
        if (Array.isArray(value)) {
            // Sorted so two identical mandates always read identically — an incidental ordering
            // difference must not look like a change the checker has to weigh.
            const items = value.map(item =>
                humanizeValues ? changeRequest.humanizeValue(String(item)) : String(item));
            return items.length === 0 ? EMPTY_VALUE : items.sort().join(', ');
        }
        if (typeof value === 'object') {
            // Read the object out as its own labelled fields rather than dumping JSON at somebody
            // whose job is to confirm a change, not to parse a document.
            const parts = Object.keys(value)
                .filter(key => !changeRequest.isNoise(key))
                .map(key => `${changeRequest.fieldLabel(key)}: ${changeRequest.display(value[key], key)}`)
                .filter(part => !part.endsWith(`: ${EMPTY_VALUE}`));
            return parts.length === 0 ? EMPTY_VALUE : parts.join(', ');
        }
        if (typeof value === 'boolean') {
            return value ? 'Yes' : 'No';
        }
        return humanizeValues ? changeRequest.humanizeValue(String(value)) : String(value);
    },

    // A stored document we cannot read must not take the whole panel down — the checker still has
    // the operation, the client and the maker, which is enough to reject and ask for it again.
    parse: (json) => {
        if (!changeRequest.hasText(json)) {
            return {};
        }
        try {
            const parsed = JSON.parse(json);
            return isNullOrUndefined(parsed) || typeof parsed !== 'object' ? {} : parsed;
        } catch (e) {
            return {};
        }
    },

    // One tone per status, used by the queue and the details page alike, so a request never looks
    // more or less settled depending on where it is read. Same mapping as the STP queue's.
    statusBadge: (status) => {
        const tone = {
            PENDING_AUTHORIZATION: 'warning',
            COMPLETED: 'success',
            FAILED: 'danger',
            REJECTED: 'danger',
            CANCELLED: 'secondary',
            APPROVED: 'info'
        }[status] || 'secondary';

        // The words the status FILTER uses, not the enum. The enum name says nothing about whose turn
        // it is, and "FAILED" in particular reads as though the change was refused when what happened
        // is that it was approved and then would not apply — which is exactly what the attention chip,
        // the dashboard card and the client's own badge all call it. One state, one name, everywhere.
        // Anything unmapped falls back to the humanised enum so a new state is still legible.
        const label = {
            PENDING_AUTHORIZATION: 'Awaiting approval',
            COMPLETED: 'Approved and applied',
            FAILED: 'Approved but not applied',
            REJECTED: 'Rejected',
            CANCELLED: 'Cancelled'
        }[status] || changeRequest.humanize(status);
        return `<span class="badge bg-soft-${tone} text-${tone}">${escapeHtml(label)}</span>`;
    },

    /**
     * The captured values, as an old/new comparison wherever there is a "before" to compare against.
     * A checker deciding "change user details" cannot judge anything from the new values alone —
     * whether an email change is a correction or a redirection is only visible beside the old one.
     *
     * On an edit the CHANGED fields are listed first and the unchanged ones are collapsed behind a
     * toggle. They are not dropped: the risk dual control exists to catch is an extra change riding
     * along inside an innocuous-looking edit, so "nothing else moved" is precisely the assertion the
     * checker is signing, and it has to be something they can see rather than something they trust
     * the screen to have filtered correctly.
     */
    renderChanges: (request) => {
        const captured = changeRequest.parse(request.payload);
        const before = changeRequest.parse(request.beforeSnapshot);

        const fields = Object.keys(captured).filter(field => !changeRequest.isNoise(field));
        // The snapshot covers only the fields the operation can change, so it is the field list
        // whenever the request carries no payload of its own (a deletion, an unlink).
        Object.keys(before).forEach(field => {
            if (!fields.includes(field) && !changeRequest.isNoise(field)) {
                fields.push(field);
            }
        });

        const showBefore = Object.keys(before).length > 0;
        toggleElementVisibility('requestBeforeHeading', showBefore);

        const changedRows = [];
        const unchangedRows = [];

        fields.forEach(field => {
            const oldValue = changeRequest.display(before[field], field);
            const newValue = changeRequest.display(captured[field], field);

            // A field the operation carries but nobody filled in on either side is not a decision —
            // it is a blank line the checker reads past to reach the ones that matter.
            if (oldValue === EMPTY_VALUE && newValue === EMPTY_VALUE) {
                return;
            }
            // A brand new user is always created inactive and becomes active when they set their
            // password. On a create that row is not a choice anybody made, and "Active: No" reads to
            // a checker as though they are about to approve a disabled account. On an EDIT it is the
            // whole point of the change, so it only goes when there is no before to compare against.
            if (!showBefore && field === 'active') {
                return;
            }

            const changed = showBefore && oldValue !== newValue;

            // The diff is carried by STRUCTURE ALONE — the replaced value struck through, the new
            // one in bold — and by no colour at all.
            //
            // Red/green is the familiar diff pair and the wrong one here: on this page red and green
            // ARE the Reject and Approve buttons, so a red "before" and a green "after" would read as
            // the screen recommending the change on the one screen whose job is an impartial
            // decision. Amber was no better — it is this app's warning tone, and it told the checker
            // something was wrong with a field that had merely changed, which is the whole point of
            // the row. Struck-through-plus-bold says "this was replaced by that" and says nothing
            // else, and it is the version a colour-blind reader gets too.
            // data-label feeds the phone layout: below md the three columns stack and each value is
            // announced by its own heading, the same shape initServerSideDataTable gives a list. A
            // three-column comparison at 375px otherwise clips the SUBMITTED column off the screen —
            // and that column is the entire reason the checker opened the page.
            const beforeCell = showBefore
                ? (changed
                    ? `<td class="text-muted" data-label="Currently"><s>${escapeHtml(oldValue)}</s></td>`
                    : `<td class="text-muted" data-label="Currently">${escapeHtml(oldValue)}</td>`)
                : '';
            const newCell = changed
                ? `<td class="fw-semibold" data-label="Submitted">${escapeHtml(newValue)}</td>`
                : `<td data-label="Submitted">${escapeHtml(newValue)}</td>`;
            const row = `<tr><td class="change-diff-field" data-label="Field">`
                + `${escapeHtml(changeRequest.fieldLabel(field))}</td>${beforeCell}${newCell}</tr>`;

            (changed || !showBefore ? changedRows : unchangedRows).push(row);
        });

        if (changedRows.length === 0 && unchangedRows.length === 0) {
            $('#requestChangesBody').empty();
            $('#requestUnchangedBody').empty();
            toggleElementVisibility('requestNoChanges', true);
            $('#requestChangesTitle').text('Submitted details');
            return;
        }
        toggleElementVisibility('requestNoChanges');

        // The unchanged rows ride in the same table so the columns line up — a second table would
        // misalign the moment a value is wide — but in their own tbody, so the toggle shows or hides
        // one element by id through the visibility helper rather than flipping a class per row.
        $('#requestChangesBody').html(changedRows.join(''));
        $('#requestUnchangedBody').html(unchangedRows.join(''));
        toggleElementVisibility('requestUnchangedBody');

        $('#requestChangesTitle').text(showBefore
            ? `What changes (${changedRows.length})`
            : 'Submitted details');
        changeRequest.renderUnchangedToggle(showBefore ? unchangedRows.length : 0);
    },

    renderUnchangedToggle: (count) => {
        const toggle = $('#unchangedToggle');
        if (!toggle.length) {
            return;
        }
        if (count === 0) {
            toggleElementVisibility('unchangedToggle');
            return;
        }
        // Chevron + a bordered button: as bare ghost text this read as a sentence nobody clicked.
        // The count is a number the page computed, so it is safe to interpolate.
        toggle.html(`<i class="bi-chevron-down me-1"></i>Show ${count} unchanged `
            + `field${count === 1 ? '' : 's'}`);
        toggleElementVisibility('unchangedToggle', true);
    }
};
