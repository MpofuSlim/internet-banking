/**
 * Back Office Client Approvals Controller — the queue of client changes one officer captured and
 * another must decide. Modelled on the STP message-action approval flow (backoffice/stp), which
 * runs on the same approval machinery, so the two-factor step behaves identically across the two.
 */
let changeRequestsDataTable;
let statusFilter;
// The request the detail modal is currently showing — every decision acts on this one.
let currentRequest = null;

// Statuses a checker can still act on. Named rather than inlined so the buttons, the badge tone and
// the empty state cannot disagree about what "still open" means.
const OPEN_STATUS = 'PENDING_AUTHORIZATION';

const setup = {
    bindUI: () => {
        statusFilter = $('#statusFilter');
    },
    loadData: () => {
        initServerSideDataTable(
            '#changeRequestsDataTable',
            '/api/back-office/onboarding/requests/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                // The server owns the ordering (oldest work first while filtering to the open queue,
                // newest first for history) and there is no free-text search behind this list, so
                // DataTables' own box would promise something the endpoint cannot do.
                searching: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'},
                extraData: () => ({status: statusFilter.val()})
            }
        );
        // The init helper does not return the API; grab it by selector for ajax.reload().
        changeRequestsDataTable = $('#changeRequestsDataTable').DataTable();

        events.loadPendingCount();
    },
    onClickEvents: () => {
        $('#filterBtn').on('click', function () {
            // Back to page one: a filter applied on page 9 of the old result set shows an empty table.
            changeRequestsDataTable.ajax.reload();
        });

        $('#clearFilterBtn').on('click', function () {
            statusFilter.val(OPEN_STATUS).trigger('change');
            changeRequestsDataTable.ajax.reload();
        });

        // Delegated: the rows are redrawn on every page, filter and reload, so a handler bound to the
        // buttons themselves would stop firing after the first draw.
        $('#changeRequestsDataTable').on('click', '.js-open-request', function () {
            events.openRequest($(this).data('request-id'));
        });

        $('#approveRequestBtn').on('click', function () {
            events.initiateApproval();
        });

        $('#approveForm').on('submit', function (ev) {
            ev.preventDefault();
            events.approve();
        });

        $('#rejectRequestForm').on('submit', function (ev) {
            ev.preventDefault();
            if (!this.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            events.reject($('#rejectReasonInput').val().trim());
        });

        $('#cancelRequestBtn').on('click', function () {
            events.cancel();
        });

        // "Haven't received it?" — resend the verification code (same channel / alternate).
        $('#resendTokenBtn').on('click', function () {
            events.resendToken(false);
        });
        $('#resendTokenAltBtn').on('click', function () {
            events.resendToken(true);
        });
    },
    // A closed modal keeps its DOM: without this the six code boxes still hold a code a resend has
    // already invalidated (so the retry fails for a reason nobody can see), and was-validated keeps
    // the red state on a reason the user has since fixed.
    modalEvents: () => {
        $('#approvalModal, #rejectRequestModal').on('hidden.bs.modal', function () {
            $('.code-input').val('');
            $('#authCodeInput').val('');
            $('#rejectReasonInput').val('');
            $(this).find('form').removeClass('was-validated');
        });
    }
};

const events = {
    loadPendingCount: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/onboarding/requests/pending/count',
            success: function (response) {
                if (isNullOrUndefined(response) || !response.pending) {
                    // A chip that permanently reads zero is a chip people stop seeing.
                    toggleElementVisibility('pendingChip');
                    return;
                }
                $('#pendingChipCount').text(response.pending);
                toggleElementVisibility('pendingChip', true);
            },
            error: function () {
                // The count decorates the page; it is never the reason a checker cannot work, so a
                // failed read hides the chip rather than shouting at them.
                toggleElementVisibility('pendingChip');
            }
        });
    },

    openRequest: (requestId) => {
        currentRequest = null;
        toggleElementVisibility('requestDetailLoading', true);
        toggleElementVisibility('requestDetailBody');
        toggleElementsVisibility(['approveRequestBtn', 'rejectRequestBtn', 'cancelRequestBtn']);
        $('#requestDetailModal').modal('show');

        $.ajax({
            type: 'GET',
            url: `/api/back-office/onboarding/requests/${encodeURIComponent(requestId)}`,
            success: function (request) {
                currentRequest = request;
                helpers.renderRequest(request);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Unable to open this request right now.');
                displayToaster('Request failed', message, 'error');
                $('#requestDetailModal').modal('hide');
            }
        });
    },

    initiateApproval: () => {
        disableFormSubmit(true, $('#approveRequestBtn'));
        $.ajax({
            type: 'POST',
            url: '/api/back-office/onboarding/requests/initiate/approval',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: currentRequest.id}),
            success: function (response) {
                // Refusals (approving your own capture, department segregation, already voted) arrive
                // as HTTP 200 with a non-success code and NO actionId — opening the modal would post
                // an undefined action id and bury the real refusal message.
                if (!isSuccessfulResponse(response)) {
                    displayToaster('Request failed', response.responseDescription, 'error');
                    return;
                }
                $('#approvalActionIdInput').val(response.actionId);
                $('#approvalReferenceInput').val(response.reference);
                $('#approvalTitle').text('Approve ' + helpers.humanize(currentRequest.operation));

                // A checker with two-factor switched off gets no code — asking for one they will never
                // receive strands the approval. The boxes are DISABLED when hidden: they are required
                // fields, and a hidden required field blocks the form's native submit.
                if (response.twoFactorAuthEnabled) {
                    $('#verificationCodeSpan').text(response.reference);
                    $('#authInputDisplayDiv input').prop('disabled', false);
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                    toggleElementVisibility('noAuthDisplayDiv');
                } else {
                    $('#authInputDisplayDiv input').prop('disabled', true);
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                    toggleElementVisibility('noAuthDisplayDiv', true);
                }

                $('#requestDetailModal').modal('hide');
                $('#approvalModal').modal('show');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong starting the approval');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#approveRequestBtn'));
            }
        });
    },

    // A fresh verification code, same or alternate channel — the modal stays open, only the
    // reference refreshes.
    resendToken: (alternateChannel) => {
        disableFormSubmit(true, $('#resendTokenBtn'));
        disableFormSubmit(true, $('#resendTokenAltBtn'));
        $.ajax({
            type: 'POST',
            url: alternateChannel
                ? '/api/back-office/onboarding/requests/resendToken/alternateChannel'
                : '/api/back-office/onboarding/requests/resend-token',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: $('#approvalActionIdInput').val(),
                reference: $('#approvalReferenceInput').val()
            }),
            success: function (response) {
                $('#approvalActionIdInput').val(response.actionId);
                $('#approvalReferenceInput').val(response.reference);
                $('#verificationCodeSpan').text(response.reference);
                // The old code is dead the moment a new one is issued — leaving it in the boxes means
                // the next digit typed lands on top of it and the approval fails again.
                $('.code-input').val('');
                $('#authCodeInput').val('');
                $('#twoStepCodeInput1').focus();
                displayToaster('Code sent', 'A new verification code is on its way', 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong resending the code');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#resendTokenBtn'));
                disableFormSubmit(false, $('#resendTokenAltBtn'));
            }
        });
    },

    approve: () => {
        disableFormSubmit(true, $('#approveSubmitBtn'));
        disableFormSubmit(true, $('#approveCloseBtn'));
        $.ajax({
            type: 'POST',
            url: '/api/back-office/onboarding/requests/approve',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: $('#approvalActionIdInput').val(),
                reference: $('#approvalReferenceInput').val(),
                token: $('#authCodeInput').val()
            }),
            success: function (request) {
                // The DECISION succeeded; whether the change could then be applied is a separate
                // outcome the checker must be told about, not folded into one cheerful message.
                if (request.status === 'COMPLETED') {
                    displayToaster('Change approved', 'The change has been applied to the client', 'success');
                } else if (request.status === 'FAILED') {
                    displayToaster('Approved, but not applied',
                        request.failureMessage || 'The change could not be applied — it must be captured again',
                        'error');
                } else {
                    displayToaster('Approval recorded', 'Further approval is still required', 'success');
                }
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong approving this change');
                displayToaster('Approval failed', message, 'error');
                // A rejected code is spent — leaving it in the boxes means the retry types on top of
                // it and fails again.
                $('.code-input').val('');
                $('#authCodeInput').val('');
                $('#twoStepCodeInput1').focus();
                disableFormSubmit(false, $('#approveSubmitBtn'));
                disableFormSubmit(false, $('#approveCloseBtn'));
            }
        });
    },

    reject: (reason) => {
        disableFormSubmit(true, $('#rejectSubmitBtn'));
        disableFormSubmit(true, $('#rejectCloseBtn'));
        $.ajax({
            type: 'POST',
            url: '/api/back-office/onboarding/requests/reject',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: currentRequest.id, message: reason}),
            success: function () {
                displayToaster('Change rejected', 'The officer who captured it has been told why', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong rejecting this change');
                displayToaster('Rejection failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#rejectSubmitBtn'));
                disableFormSubmit(false, $('#rejectCloseBtn'));
            }
        });
    },

    cancel: () => {
        disableFormSubmit(true, $('#cancelRequestBtn'));
        $.ajax({
            type: 'POST',
            url: `/api/back-office/onboarding/requests/${encodeURIComponent(currentRequest.id)}/cancel`,
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Request withdrawn', 'You can capture it again at any time', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong withdrawing this request');
                displayToaster('Withdrawal failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#cancelRequestBtn'));
            }
        });
    }
};

const helpers = {
    humanize: (value) => isNullOrUndefined(value) ? '' : String(value).replaceAll('_', ' '),

    hasText: (value) => !isNullOrUndefined(value) && String(value).trim() !== '',

    // One tone per status, used by the table and the detail panel alike, so a request never looks
    // more or less settled depending on where it is read.
    statusBadge: (status) => {
        const tone = {
            PENDING_AUTHORIZATION: 'warning',
            COMPLETED: 'success',
            FAILED: 'danger',
            REJECTED: 'danger',
            CANCELLED: 'secondary',
            APPROVED: 'info'
        }[status] || 'secondary';

        // "Awaiting approval" rather than the raw state: the queue is read by people, and the enum
        // name says nothing about whose turn it is.
        const label = status === OPEN_STATUS ? 'Awaiting approval' : helpers.humanize(status);
        return `<span class="badge bg-soft-${tone} text-${tone}">${escapeHtml(label)}</span>`;
    },

    tableColumns: () => [
        {
            data: 'created',
            render: function (data) {
                return isNullOrUndefined(data) ? '-' : moment(data).format("DD MMM YYYY HH:mm");
            }
        },
        {
            data: 'operation',
            render: function (data) {
                return escapeHtml(helpers.humanize(data));
            }
        },
        {
            data: 'clientName',
            render: function (data) {
                return helpers.hasText(data) ? escapeHtml(data) : '<span class="text-muted">-</span>';
            }
        },
        {
            data: 'displayName',
            render: function (data) {
                return helpers.hasText(data) ? escapeHtml(data) : '<span class="text-muted">-</span>';
            }
        },
        {
            data: 'makerName',
            render: function (data) {
                return helpers.hasText(data) ? escapeHtml(data) : '<span class="text-muted">-</span>';
            }
        },
        {
            data: 'status',
            render: function (data) {
                return helpers.statusBadge(data);
            }
        },
        {
            data: 'id',
            orderable: false,
            render: function (data) {
                // Every row opens, decided ones included: a maker comes here to find out WHY theirs
                // was rejected, and the reason lives in the detail panel.
                return `<button type="button" class="btn btn-sm btn-soft-primary js-open-request"
                                data-request-id="${escapeHtml(data)}">
                            <i class="bi-eye me-1"></i> Review
                        </button>`;
            }
        }
    ],

    renderRequest: (request) => {
        $('#requestDetailTitle').text(helpers.humanize(request.operation));

        const summary = [
            ['Client', request.clientName],
            ['Record', request.displayName],
            ['Captured by', request.makerName],
            ['Captured', request.created ? moment(request.created).format("DD MMM YYYY HH:mm") : null]
        ].filter(row => helpers.hasText(row[1]))
            .map(row => `<dt class="col-sm-4">${escapeHtml(row[0])}</dt>
                         <dd class="col-sm-8">${escapeHtml(row[1])}</dd>`)
            .join('');

        $('#requestSummary').html(summary
            + `<dt class="col-sm-4">Status</dt><dd class="col-sm-8">${helpers.statusBadge(request.status)}</dd>`);

        helpers.renderChanges(request);
        helpers.renderOutcome(request);

        // A checker may never approve their own capture — the engine refuses it whatever the buttons
        // say, so showing the button would only produce a bare refusal after two more clicks.
        const open = request.status === OPEN_STATUS;
        toggleElementVisibility('ownRequestNotice', open && request.ownRequest);
        toggleElementsVisibility(['approveRequestBtn', 'rejectRequestBtn'], open && !request.ownRequest);
        toggleElementVisibility('cancelRequestBtn', open && request.ownRequest);

        toggleElementVisibility('requestDetailLoading');
        toggleElementVisibility('requestDetailBody', true);
    },

    /**
     * The captured values, as an old/new comparison wherever there is a "before" to compare against.
     * A checker deciding "update user details" cannot judge anything from the new values alone —
     * whether an email change is a correction or a redirection is only visible beside the old one.
     */
    renderChanges: (request) => {
        const captured = helpers.parse(request.payload);
        const before = helpers.parse(request.beforeSnapshot);
        // Identity keys carry no decision. The record they name is already the "Record" line in the
        // summary above, and a raw UUID row sitting among the real changes is pure noise — worse,
        // it can never match a before-value and so always renders as if something had changed.
        const identityKeys = ['id', 'userId', 'linkId'];
        const fields = Object.keys(captured).filter(field => !identityKeys.includes(field));

        // The snapshot covers only the fields the operation can change, so it is the field list
        // whenever the request carries no payload of its own (a deletion, an unlink).
        Object.keys(before).forEach(field => {
            if (!fields.includes(field) && !identityKeys.includes(field)) {
                fields.push(field);
            }
        });

        const showBefore = Object.keys(before).length > 0;
        toggleElementVisibility('requestBeforeHeading', showBefore);
        $('#requestChangesTitle').text(showBefore ? 'What changes' : 'Captured details');

        if (fields.length === 0) {
            $('#requestChangesBody').empty();
            toggleElementVisibility('requestNoChanges', true);
            return;
        }
        toggleElementVisibility('requestNoChanges');

        const rows = fields.map(field => {
            const oldValue = helpers.display(before[field], field);
            const newValue = helpers.display(captured[field], field);
            // Only a field that actually moves is emphasised — highlighting everything highlights
            // nothing, and a tier or mandate change must stand out from the values riding along
            // beside it unchanged.
            const changed = showBefore && oldValue !== newValue;
            const beforeCell = showBefore
                ? `<td class="text-muted">${escapeHtml(oldValue)}</td>`
                : '';
            const newCell = changed
                ? `<td class="fw-semibold text-warning">${escapeHtml(newValue)}</td>`
                : `<td>${escapeHtml(newValue)}</td>`;

            return `<tr><td>${escapeHtml(helpers.fieldLabel(field))}</td>${beforeCell}${newCell}</tr>`;
        }).join('');

        $('#requestChangesBody').html(rows);
    },

    renderOutcome: (request) => {
        const outcome = {
            REJECTED: request.rejectedReason
                ? `Rejected — ${request.rejectedReason}`
                : 'Rejected. No reason was recorded.',
            FAILED: request.failureMessage
                ? `Approved, but the change could not be applied — ${request.failureMessage}`
                : 'Approved, but the change could not be applied.',
            CANCELLED: 'Withdrawn by the officer who captured it.',
            COMPLETED: 'Approved and applied to the client.'
        }[request.status];

        if (!helpers.hasText(outcome)) {
            toggleElementVisibility('requestOutcome');
            return;
        }
        $('#requestOutcomeText').text(outcome);
        toggleElementVisibility('requestOutcome', true);
    },

    // A stored document we cannot read must not take the whole panel down — the checker still has the
    // operation, the client and the maker, which is enough to reject and ask for it again.
    parse: (json) => {
        if (!helpers.hasText(json)) {
            return {};
        }
        try {
            const parsed = JSON.parse(json);
            return isNullOrUndefined(parsed) || typeof parsed !== 'object' ? {} : parsed;
        } catch (e) {
            return {};
        }
    },

    // The payload keys are the wire names of the submitted form, which are camelCase — the underscore
    // swap that humanises an enum cannot read them.
    fieldLabel: (field) => field
        .replace(/([A-Z])/g, ' $1')
        .replace(/^./, first => first.toUpperCase())
        .trim(),

    /**
     * Fields whose values are enum constants, and so are the only ones worth humanising. Everything
     * else is rendered EXACTLY as captured: a username, an account name or a company name can legally
     * contain an underscore, and swapping it for a space would show the checker a value that differs
     * from the one about to be applied — on the screen whose entire job is confirming they match.
     * Worse, the comparison runs on these rendered strings, so an edit that only changes an
     * underscore would show as no change at all.
     */
    ENUM_FIELDS: ['status', 'authType', 'participantType', 'permissions', 'accountType', 'currency'],

    display: (value, field) => {
        if (isNullOrUndefined(value)) {
            return '-';
        }
        const humanizeValues = helpers.ENUM_FIELDS.includes(field);
        if (Array.isArray(value)) {
            // Sorted so two identical mandates always read identically — an incidental ordering
            // difference must not look like a change the checker has to weigh.
            const items = value.map(item => humanizeValues ? helpers.humanize(String(item)) : String(item));
            return items.length === 0 ? '-' : items.sort().join(', ');
        }
        if (typeof value === 'object') {
            return JSON.stringify(value);
        }
        if (typeof value === 'boolean') {
            return value ? 'Yes' : 'No';
        }
        return humanizeValues ? helpers.humanize(String(value)) : String(value);
    }
};

$(document).ready(function () {
    setup.bindUI();
    setup.loadData();
    setup.onClickEvents();
    setup.modalEvents();

    if (typeof initializeOtpEvents === 'function') {
        initializeOtpEvents();
    }
});
