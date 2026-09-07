/**
 * Back Office Client Approval details — one captured change, and the decision on it.
 *
 * A page rather than a modal, matching the STP message-details screen it is modelled on: the
 * approvers' notification links straight here, the four-eyes record has somewhere to live, and a
 * wide old/new diff does not need an inner scrollbar. Shared rendering (operation names, field
 * labels, the diff) lives in change-request-common.js so this page and the queue cannot disagree.
 */
let currentRequest = null;
// Read from the path, the way the STP details page does it — the server rendered the page for this
// id, so it is the one piece of state the script can trust without an extra round trip.
const requestId = window.location.pathname.split('/').filter(Boolean).pop();

const setup = {
    loadData: () => {
        events.loadRequest();
    },
    onClickEvents: () => {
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

        // Confirmed first: a cancelled request cannot be revived, only captured again from scratch,
        // and the button sits beside Reject on a page a maker may reach from an email link.
        $('#cancelRequestBtn').on('click', function () {
            confirmationPrompt(events.cancel, 'Cancel this request?',
                'It will not be applied and cannot be reopened. You can capture the change again at any time.');
        });

        // The unchanged fields are present but out of the way until asked for — see the comment on
        // renderChanges for why they are kept at all.
        $('#unchangedToggle').on('click', function () {
            const show = !isElementVisible('requestUnchangedBody');
            toggleElementVisibility('requestUnchangedBody', show);
            const count = $('#requestUnchangedBody tr').length;
            $(this).html(show
                ? '<i class="bi-chevron-up me-1"></i>Hide unchanged fields'
                : `<i class="bi-chevron-down me-1"></i>Show ${count} unchanged `
                  + `field${count === 1 ? '' : 's'}`);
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
    loadRequest: () => {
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
                // Nothing to decide and nothing to read — send them back to the queue rather than
                // leaving a permanently empty page with a spinner on it.
                setTimeout(function () {
                    window.location.href = '/back-office/onboarding/approvals';
                }, 2000);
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
                $('#approvalTitle').text(changeRequest.operationLabel(currentRequest.operation));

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
                        request.failureMessage || 'The change could not be applied — it must be initiated again',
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
                displayToaster('Change rejected', 'The user who initiated it has been told why', 'success');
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
                // Same words the STP queue uses for the same action — one vocabulary across the
                // back office, so cancelling here reads as the thing an operator already knows.
                displayToaster('Request cancelled', 'You can raise a new request at any time', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong cancelling this request');
                displayToaster('Cancellation failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#cancelRequestBtn'));
            }
        });
    }
};

const helpers = {
    /**
     * Show/hide a decision button that may not be on the page at all.
     *
     * Approve and Reject are stripped from the markup by sec:authorize for anyone without an approve
     * authority — which is every maker, on every request they open. The shared
     * toggleElementVisibility logs a console error for an id it cannot find (right for a typo, wrong
     * for a button deliberately withheld by the permission gate).
     */
    toggleIfPresent: (elementIds, show) => {
        elementIds
            .filter(elementId => document.getElementById(elementId) !== null)
            .forEach(elementId => toggleElementVisibility(elementId, show));
    },

    renderRequest: (request) => {
        const label = changeRequest.operationLabel(request.operation);
        $('#requestTitle').text(label);
        document.title = `${label} | Online Banking - InnBucks MicroBank`;
        $('#requestStatusBadge').replaceWith(
            $(changeRequest.statusBadge(request.status)).attr('id', 'requestStatusBadge').addClass('ms-2'));
        // The client only. "Change client details" does not say WHOSE, and on a phone the Record
        // card is below the fold, so the name earns its place in the heading. Who initiated it does
        // not: that is a record field, and it is already one line down in the Record card.
        $('#requestSubtitle').text(request.clientName || '');

        // ⚠️ WHO approved is not on the request yet — until it is, the second half of the four-eyes
        // record lives only in the audit trail. The row below says WHEN it was decided.
        //
        // "Initiated On/By" and "Approved On" are the transaction page's words, used here and on the
        // STP queue so one vocabulary covers every maker-checker surface. The decision row is named
        // after what actually happened: calling a rejection "Approved On" would have the screen
        // assert the opposite of the decision it is displaying.
        const decisionLabel = {
            REJECTED: 'Rejected On',
            CANCELLED: 'Cancelled On'
        }[request.status] || 'Approved On';

        // Lists, because the engine records every approver a mandate required — the way a transaction
        // does. Each name carries its own tick, borrowed from the transaction details page: a
        // signature belongs to a person, so two approvers read as two signatures rather than one
        // comma-separated string. Names are user input; escape before they meet the icon markup.
        const signatures = (list, tone, title) => {
            if (!Array.isArray(list)) {
                return '';
            }
            return list.filter(changeRequest.hasText)
                .map(name => `<div>${escapeHtml(name)}
                        <i class="bi-patch-check-fill text-${tone} ms-1" title="${title}"
                           aria-label="${title}"></i></div>`)
                .join('');
        };

        // [label, value, isHtml]
        // "Applies To" is the thing being changed — a username, an account number, an individual.
        // It is dropped when it IS the client (a client-details edit, a status change), where it
        // only repeated the line above it and left the reader working out what the difference was
        // meant to be. Shown only when it names something the Client line does not.
        const appliesTo = changeRequest.hasText(request.displayName)
                && request.displayName !== request.clientName
            ? request.displayName
            : null;

        // The client, as a link back to its own page wherever we know which kind it is. A checker
        // deciding a change frequently wants to look at the client first — what else is on the
        // record, who else is a user there — and without a link the only route is to memorise the
        // name, leave the request, and search for it. Corporates and individuals live under
        // different paths, which is why the server sends the type.
        // Onboarding an individual has NO client to point at while it waits — that is the whole point
        // of the gate, the profile does not exist until a checker approves. Once it does, the created
        // profile is the client this request is about, so the link appears then and not before.
        const onboardsAnIndividual = request.operation === 'CREATE_INDIVIDUAL_CLIENT';
        const clientId = changeRequest.hasText(request.clientId)
            ? request.clientId
            : (onboardsAnIndividual ? request.createdResourceId : null);
        const clientType = request.clientType || (onboardsAnIndividual ? 'INDIVIDUAL' : null);
        // A created individual has no clientName on the row; the display name IS the person.
        const clientLabel = changeRequest.hasText(request.clientName)
            ? request.clientName
            : request.displayName;

        const clientPath = {
            CORPORATE: '/back-office/clients/corporates/',
            INDIVIDUAL: '/back-office/clients/individuals/'
        }[clientType];

        if (clientPath && changeRequest.hasText(clientId) && changeRequest.hasText(clientLabel)) {
            $('#backToClientLink').attr('href',
                `${clientPath}${encodeURIComponent(clientId)}/details`);
            // The client is NAMED on the button — "View Glowify" tells the checker where they are
            // about to go, where a generic "View client" makes them look elsewhere to find out.
            $('#backToClientText').text(`View ${clientLabel}`);
            toggleElementVisibility('backToClientLink', true);
        }

        const summary = [
            // Plain text: opening the client is offered ONCE, as the button in the page header where
            // navigation lives. A second link to the same place inside the record list was clutter.
            ['Client', clientLabel],
            ['Applies To', appliesTo],
            ['Initiated By', request.makerName],
            ['Initiated On', request.created ? moment(request.created).format("DD MMM YYYY HH:mm") : null],
            ['Approved By', signatures(request.approvedBy, 'success', 'Approved'), true],
            ['Rejected By', signatures(request.rejectedBy, 'danger', 'Rejected'), true],
            // A row beside the person who gave it, not a banner — the transaction page's shape. The
            // reason is the record of WHY, so it belongs with the rest of the record.
            ['Rejection Reason', request.rejectedReason],
            [decisionLabel, request.processed ? moment(request.processed).format("DD MMM YYYY HH:mm") : null]
        ].filter(row => changeRequest.hasText(row[1]))
            .map(row => `<dt class="col-5 text-muted fw-normal">${escapeHtml(row[0])}</dt>
                         <dd class="col-7">${row[2] ? row[1] : escapeHtml(row[1])}</dd>`)
            .join('');
        $('#requestSummary').html(summary);

        changeRequest.renderChanges(request);
        helpers.renderOutcome(request);

        // A checker may never approve their own capture — the engine refuses it whatever the buttons
        // say, so showing the button would only produce a bare refusal after two more clicks.
        const open = request.status === OPEN_STATUS;
        helpers.toggleIfPresent(['ownRequestNotice'], open && request.ownRequest);
        helpers.toggleIfPresent(['approveRequestBtn', 'rejectRequestBtn'], open && !request.ownRequest);
        helpers.toggleIfPresent(['cancelRequestBtn'], open && request.ownRequest);

        toggleElementVisibility('requestLoading');
        toggleElementVisibility('requestBody', true);
    },

    renderOutcome: (request) => {
        // FAILED only. COMPLETED and CANCELLED restate their own status badge, and a rejection's
        // reason now sits in the record list beside the person who gave it, the way a transaction
        // shows one. What is left is the single state nothing else on the page accounts for: the
        // bank approved a change and then could not apply it, which is the only outcome here that
        // still needs somebody to do something.
        const outcome = {
            FAILED: request.failureMessage
                ? `Approved, but the change could not be applied — ${request.failureMessage}`
                : 'Approved, but the change could not be applied.'
        }[request.status];

        if (!changeRequest.hasText(outcome)) {
            toggleElementVisibility('requestOutcome');
            return;
        }

        // Same tones as the status badge, so the banner and the badge can never disagree about how
        // good or bad the outcome was. A grey "could not be applied" is the one that matters: it is
        // the only line on the page asking somebody to do something.
        const tone = {
            COMPLETED: 'success',
            FAILED: 'danger',
            REJECTED: 'danger',
            CANCELLED: 'secondary'
        }[request.status] || 'secondary';
        $('#requestOutcome')
            .removeClass('alert-soft-success alert-soft-danger alert-soft-secondary')
            .addClass(`alert-soft-${tone}`);

        $('#requestOutcomeText').text(outcome);
        toggleElementVisibility('requestOutcome', true);
    }
};

$(document).ready(function () {
    setup.loadData();
    setup.onClickEvents();
    setup.modalEvents();

    if (typeof initializeOtpEvents === 'function') {
        initializeOtpEvents();
    }
});
