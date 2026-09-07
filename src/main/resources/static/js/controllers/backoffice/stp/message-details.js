/**
 * Back Office STP Message Details Controller — standalone view of one MT103.
 * A page rather than a modal on purpose: the URL is pasteable into tickets and TrustLink
 * queries, and later STP actions (resubmit/repair) will grow on this screen.
 *
 * Layout tells the payment's story in three registers:
 *   - Hero: who is paying whom, how much, where it stands (the bank-receipt read).
 *   - Journey: the message's hops, SWIFT-gpi tracker style, fed by the event timeline.
 *   - MT103: annotated tag-by-tag for reading, raw for byte-exact comparison with TrustLink.
 * Every value on this page is upstream text — escapeHtml() everywhere, .text() for the raw lob.
 */
let currentMessage = null;
// The one pending maker-checker request on this message (null when none). Set by actions.load.
let currentAction = null;
// The journey's three sources, each arriving on its own AJAX call. renderJourney() composes
// whatever has landed so far and is re-run on every arrival — no ordering assumptions.
let journeyEvents = null;   // the upstream timeline (message.events)
let actionHistory = [];     // LOCAL action requests; decided ones (rejected/failed/cancelled) become steps
// True only while TrustLink's calendar says today is a non-business day (set by loadHeldNotice).
// An outbound PENDING message is then HELD until the next business day, not merely queued for the
// next poller run - a distinction the status badge says out loud.
let gateClosed = false;

// :4: block tag meanings — the subset MT103 traffic actually carries. Unknown tags still render,
// just without a translation line.
const MT103_TAGS = {
    '20': "Sender's reference",
    '13C': 'Time indication',
    '23B': 'Bank operation code',
    '23E': 'Instruction code',
    '26T': 'Transaction type code',
    '32A': 'Value date / currency / amount',
    '33B': 'Instructed currency / amount',
    '36': 'Exchange rate',
    '50A': 'Ordering customer (sender)',
    '50F': 'Ordering customer (sender)',
    '50K': 'Ordering customer (sender)',
    '52A': 'Ordering institution (sender bank)',
    '52D': 'Ordering institution (sender bank)',
    '53B': "Sender's correspondent",
    '56A': 'Intermediary institution',
    '56D': 'Intermediary institution',
    '57A': 'Beneficiary bank',
    '57D': 'Beneficiary bank',
    '59': 'Beneficiary customer',
    '59A': 'Beneficiary customer',
    '70': 'Remittance information',
    '71A': 'Details of charges',
    '72': 'Sender to receiver information'
};

const setup = {
    loadData: () => {
        // /back-office/stp/messages/{messageId} — the id is the last path segment.
        const segments = window.location.pathname.split('/').filter(segment => segment !== '');
        events.loadMessage(segments[segments.length - 1]);
    },
    onClickEvents: () => {
        // Dedicated handler (not .copy-id-btn): the shared handler toasts the copied value, and a
        // whole MT103 in a toast is noise.
        $('#copyRawMessageBtn').on('click', function () {
            copyToClipboard(isNullOrUndefined(currentMessage) ? '' : currentMessage.rawMessage)
                .then(function () {
                    displayToaster('Copied', 'The raw MT103 is on your clipboard', 'success');
                })
                .catch(function () {
                    displayToaster('Copy failed', 'Switch to the Raw view and copy the text manually', 'error');
                });
        });

        // Download the message exactly as exchanged with TrustLink, under the exact file name that
        // crossed the pickup path - so what ops sends their support desk matches what TrustLink saw.
        $('#downloadRawMessageBtn').on('click', function () {
            if (isNullOrUndefined(currentMessage) || isNullOrUndefined(currentMessage.rawMessage)) {
                displayToaster('Download failed', 'The raw message was not stored for this message', 'error');
                return;
            }

            const filename = !isNullOrUndefined(currentMessage.fileName) && currentMessage.fileName.trim() !== ''
                ? currentMessage.fileName
                : `${currentMessage.paymentReference || currentMessage.id}.txt`;

            const blob = new Blob([currentMessage.rawMessage], {type: 'text/plain;charset=utf-8'});
            const url = URL.createObjectURL(blob);
            const link = document.createElement('a');
            link.href = url;
            link.download = filename;
            document.body.appendChild(link);
            link.click();
            document.body.removeChild(link);
            URL.revokeObjectURL(url);
        });

        // ---- maker: request a resubmit / repair / reprocess ----
        $('#resubmitRequestForm').on('submit', function (ev) {
            ev.preventDefault();
            if (!this.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            actions.requestResubmit($('#resubmitReasonInput').val().trim());
        });

        $('#repairRequestForm').on('submit', function (ev) {
            ev.preventDefault();
            if (!this.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            actions.requestRepair();
        });

        $('#reprocessRequestForm').on('submit', function (ev) {
            ev.preventDefault();
            if (!this.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            actions.requestReprocess($('#reprocessReasonInput').val().trim());
        });

        // ---- checker: approve (2FA token first), reject, and maker: cancel ----
        $('#approveActionBtn').on('click', function () {
            actions.initiateApproval();
        });

        $('#stpApproveForm').on('submit', function (ev) {
            ev.preventDefault();
            actions.approve();
        });

        $('#rejectActionForm').on('submit', function (ev) {
            ev.preventDefault();
            if (!this.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            actions.reject($('#rejectReasonInput').val().trim());
        });

        $('#cancelActionBtn').on('click', function () {
            actions.cancel();
        });

        // "Haven't received it?" — resend the verification CODE (same channel / alternate).
        $('#stpResendTokenBtn').on('click', function () {
            actions.resendToken(false);
        });
        $('#stpResendTokenAltBtn').on('click', function () {
            actions.resendToken(true);
        });

        // Annotated <-> Raw: one is for reading, the other for byte-exact comparison.
        // aria-selected tracks the active class so the tablist reads correctly to a screen reader.
        $('#mt103AnnotatedTab').on('click', function () {
            $('#mt103AnnotatedTab').addClass('active').attr('aria-selected', 'true');
            $('#mt103RawTab').removeClass('active').attr('aria-selected', 'false');
            toggleElementVisibility('messageAnnotated', true);
            toggleElementVisibility('messageRawWrapper');
        });
        $('#mt103RawTab').on('click', function () {
            $('#mt103RawTab').addClass('active').attr('aria-selected', 'true');
            $('#mt103AnnotatedTab').removeClass('active').attr('aria-selected', 'false');
            toggleElementVisibility('messageAnnotated');
            toggleElementVisibility('messageRawWrapper', true);
        });
    },
    // A closed modal keeps its DOM: without this, the six code boxes still hold the code a
    // resend has already invalidated (so the retry fails for a reason nobody can see), and
    // was-validated keeps the red state on a reason the user has since fixed. Reset on close,
    // never on open — the modal is opened from a callback that has already populated it.
    modalEvents: () => {
        $('#stpApprovalModal, #resubmitRequestModal, #repairRequestModal, #reprocessRequestModal, #rejectActionModal')
            .on('hidden.bs.modal', function () {
                $('.code-input').val('');
                $('#authCodeInput').val('');
                $(this).find('form').removeClass('was-validated');
            });

        // The repair fields pre-fill from the CURRENT message every time the modal opens, so a
        // reopened modal never shows a half-edited leftover proposal.
        $('#repairRequestModal').on('show.bs.modal', function () {
            $('#repairAccountInput').val(currentMessage.beneficiaryAccount || '');
            $('#repairNameInput').val(currentMessage.beneficiaryName || '');
            $('#repairNarrationInput').val(currentMessage.paymentNarration || '');
        });
    }
}

const events = {
    loadHeldNotice: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/stp/messages/business-day-status',
            success: function (status) {
                // Only a closed gate makes a PENDING outbound message "held" - on a business day it
                // is simply queued for the next poller run and needs no banner.
                if (isNullOrUndefined(status) || status.businessDay !== false) {
                    return;
                }
                const reason = isNullOrUndefined(status.holidayName) ? '' : ` — ${status.holidayName}`;
                const releaseDay = isNullOrUndefined(status.nextBusinessDay)
                    ? 'the next business day'
                    : moment(status.nextBusinessDay).format("DD MMM YYYY");
                $('#heldNoticeText')
                    .text(`Outbound RTGS is held${reason}. This payment is queued and releases on ${releaseDay}.`);
                toggleElementVisibility('heldNotice', true);

                // The hero badges were painted before this read returned (renderMessage calls us,
                // not the other way round), so they still read a bare "PENDING". Set the flag and
                // repaint that one line - cheap, and the only place the answer is known.
                gateClosed = true;
                helpers.renderBadges(currentMessage);
            },
            error: function () {
                // Information, not a control - a failed read stays silent rather than toasting on page open.
            }
        });
    },
    loadMessage: (messageId) => {
        $.ajax({
            type: 'GET',
            url: `/api/back-office/stp/messages/${encodeURIComponent(messageId)}`,
            success: function (response) {
                helpers.renderMessage(response);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong loading the STP message');
                helpers.showError(message);
                displayToaster('Request failed', message, 'error');
            }
        });
    },
    // The LOCAL action rows on this message. The upstream timeline records only actions that were
    // approved AND succeeded, so without these steps a rejected, cancelled or upstream-failed
    // request vanishes from the page on the very reload that decided it — the moment someone is
    // investigating why nothing changed.
    loadActionHistory: (messageId) => {
        $.ajax({
            type: 'GET',
            url: `/api/back-office/stp/message-actions/history?swiftMessageId=${encodeURIComponent(messageId)}`,
            success: function (history) {
                actionHistory = isNullOrUndefined(history) ? [] : history;
                helpers.renderJourney();
            },
            error: function () {
                // Enrichment only - the journey stays readable from the upstream events alone.
            }
        });
    }
}

// Maker-checker actions on this message. Permission markers and the server-side gates always
// agree — the markers only decide what to DRAW; SecurityConfig decides what is allowed.
const actions = {
    // Per-verb permission markers — each verb has its own INITIATE/APPROVE pair, and a user may
    // hold any subset (e.g. reprocess without repair).
    markers: {
        RESUBMIT: {initiate: '#canInitiateStpResubmitMarker', approve: '#canApproveStpResubmitMarker'},
        REPAIR: {initiate: '#canInitiateStpRepairMarker', approve: '#canApproveStpRepairMarker'},
        REPROCESS: {initiate: '#canInitiateStpReprocessMarker', approve: '#canApproveStpReprocessMarker'}
    },
    canInitiate: (actionType) => !isNullOrUndefined(actions.markers[actionType])
        && $(actions.markers[actionType].initiate).length > 0,
    canApprove: (actionType) => !isNullOrUndefined(actions.markers[actionType])
        && $(actions.markers[actionType].approve).length > 0,
    currentUserId: () => $('#stpActionContext').data('current-user-id'),
    isResubmitEligible: (message) => message.direction === 'OUTBOUND'
        && ['SUBMITTED', 'FAILED', 'ERROR'].includes(message.status),
    // Repair/reprocess share one eligibility: a failed (or outcome-unknown) inbound credit.
    isInboundRetryEligible: (message) => message.direction === 'INBOUND'
        && ['FAILED', 'ERROR'].includes(message.status),

    // Decides which face the Actions card shows: pending (checker/maker/viewer), eligible
    // (request button), or nothing at all.
    load: (message) => {
        $.ajax({
            type: 'GET',
            url: `/api/back-office/stp/message-actions/pending?swiftMessageId=${encodeURIComponent(message.id)}`,
            success: function (action) {
                currentAction = isNullOrUndefined(action) || isNullOrUndefined(action.id) ? null : action;
                actions.render(message);
            },
            error: function () {
                // The panel is a convenience - a failed read leaves the page readable, no toast on open.
                currentAction = null;
                actions.render(message);
            }
        });
    },
    render: (message) => {
        toggleElementsVisibility(['resubmitEligiblePanel', 'inboundActionsPanel', 'pendingActionPanel',
            'pendingApproveActions', 'pendingMakerActions', 'pendingViewerNote']);

        if (!isNullOrUndefined(currentAction)) {
            actions.renderPending();
            toggleElementVisibility('actionPanelCard', true);
            return;
        }

        if (actions.isResubmitEligible(message) && actions.canInitiate('RESUBMIT')) {
            // SUBMITTED gets the loud warning: with no verdict read-back, the operator's
            // out-of-band check with TrustLink is the double-payment control.
            toggleElementVisibility('resubmitSubmittedWarning', message.status === 'SUBMITTED');
            toggleElementVisibility('resubmitEligiblePanel', true);
            toggleElementVisibility('actionPanelCard', true);
            return;
        }

        const mayRepair = actions.isInboundRetryEligible(message) && actions.canInitiate('REPAIR');
        const mayReprocess = actions.isInboundRetryEligible(message) && actions.canInitiate('REPROCESS');
        if (mayRepair || mayReprocess) {
            // ERROR gets the loud warning on BOTH verbs: the settlement outcome is unknown, and
            // the maker's core-banking check is the double-credit control.
            toggleElementsVisibility(['repairErrorWarning', 'reprocessErrorWarning'],
                message.status === 'ERROR');
            $('#reprocessFailureSummary').text(helpers.originalFailureText(message));
            toggleElementVisibility('requestRepairBtn', mayRepair);
            toggleElementVisibility('requestReprocessBtn', mayReprocess);
            toggleElementVisibility('inboundActionsPanel', true);
            toggleElementVisibility('actionPanelCard', true);
            return;
        }

        toggleElementVisibility('actionPanelCard');
    },
    renderPending: () => {
        const rows = [
            // humanizeWithAcronyms, not the local humanize: "RESUBMIT" has no underscore to swap,
            // so plain humanising leaves the raw shouting enum on an ops-facing panel.
            ['Action', humanizeWithAcronyms(currentAction.actionType)],
            ['Reference', currentAction.paymentReference],
            // The money is the point of the approval — an approver must see what they are
            // approving without leaving the panel. Null (not formatAmount's "- - -") when the
            // action carries no amount, so the row is dropped rather than showing a blank.
            ['Amount', isNullOrUndefined(currentAction.amount)
                ? null : formatAmount(currentAction.amount, currentAction.currency)],
            // Transactions' vocabulary, used across every maker-checker surface: one word for
            // the person who raised a thing, whatever the thing is.
            ['Initiated By', currentAction.makerName],
            ['Initiated On', isNullOrUndefined(currentAction.created)
                ? null : moment(currentAction.created).format("DD MMM YYYY HH:mm")],
            ['Reason', currentAction.reason]
        ].filter(row => helpers.hasText(row[1]));

        $('#pendingActionSummary').html(
            `<li class="list-group-item bg-light">
                <span class="text-cap small mb-0">Pending approval</span>
             </li>` + rows.map(row =>
                `<li class="list-group-item text-dark">
                    <span class="text-secondary d-block small">${escapeHtml(row[0])}</span>
                    <span>${escapeHtml(String(row[1]))}</span>
                </li>`).join(''));

        // REPAIR: the checker must SEE the before→after diff (FR10/11); REPROCESS: the failure
        // being retried. Other verbs leave the container empty.
        $('#pendingActionDetail').html(helpers.pendingActionDetail(currentAction, currentMessage));

        // The upstream timeline only learns of an action once it is APPROVED, so while a request
        // sits pending the Journey would otherwise read "No history recorded yet" beside an active
        // request — the one moment someone is most likely to be checking what has happened.
        // renderJourney reads currentAction and re-composes the whole rail.
        helpers.renderJourney();

        const isMaker = String(currentAction.maker) === String(actions.currentUserId());
        // Self-approval is refused server-side; hiding the buttons for the maker just saves the round trip.
        if (isMaker) {
            toggleElementVisibility('pendingMakerActions', true);
        } else if (actions.canApprove(currentAction.actionType)) {
            toggleElementVisibility('pendingApproveActions', true);
        } else {
            toggleElementVisibility('pendingViewerNote', true);
        }
        toggleElementVisibility('pendingActionPanel', true);
    },

    // Shared wire handling for the three request verbs. Refusals can arrive as HTTP 200 with a
    // non-success body (e.g. a TIERED tier-routing failure) — the request row is already
    // REJECTED server-side. Success on this wire is "003" (pending authorization), not "00".
    submitActionRequest: (path, payload, submitBtn, closeBtn, verb) => {
        disableFormSubmit(true, $(submitBtn));
        disableFormSubmit(true, $(closeBtn));
        $.ajax({
            type: 'POST',
            url: `/api/back-office/stp/messages/${encodeURIComponent(currentMessage.id)}/${path}`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(payload),
            success: function (response) {
                if (isSuccessfulResponse(response) || response.responseCode === '003') {
                    displayToaster('Request raised', `The ${verb} request is now pending approval`, 'success');
                    reloadPage();
                } else {
                    displayToaster('Request failed', response.responseDescription, 'error');
                }
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, `Something went wrong raising the ${verb} request`);
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $(submitBtn));
                disableFormSubmit(false, $(closeBtn));
            }
        });
    },

    requestResubmit: (reason) => actions.submitActionRequest('resubmit', {reason: reason},
        '#resubmitSubmitBtn', '#resubmitCloseBtn', 'resubmit'),

    requestRepair: () => {
        // ALL three fields ride along, pre-filled from the message; the service drops values equal
        // to the current ones, so only real edits reach the checker — and an all-unchanged proposal
        // is refused with a friendly "use reprocess" message.
        actions.submitActionRequest('repair', {
            reason: $('#repairReasonInput').val().trim(),
            changes: {
                beneficiaryAccount: $('#repairAccountInput').val().trim(),
                beneficiaryName: $('#repairNameInput').val().trim(),
                paymentNarration: $('#repairNarrationInput').val().trim()
            }
        }, '#repairSubmitBtn', '#repairCloseBtn', 'repair');
    },

    requestReprocess: (reason) => actions.submitActionRequest('reprocess', {reason: reason},
        '#reprocessSubmitBtn', '#reprocessCloseBtn', 'reprocess'),

    initiateApproval: () => {
        // Only the button whose request is in flight is disabled. #rejectActionBtn is a pure
        // modal opener (data-bs-toggle) that fires no AJAX of its own - relabelling it while a
        // DIFFERENT call runs is wrong on its own terms, and the doubled disable it caused is
        // what left the button reading "Processing..." for good.
        disableFormSubmit(true, $('#approveActionBtn'));
        $.ajax({
            type: 'POST',
            url: '/api/back-office/stp/message-actions/initiate/approval',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: currentAction.id}),
            success: function (response) {
                // Refusals (department segregation, already voted, tier ineligibility) arrive as
                // HTTP 200 with a non-"00" code and NO actionId/reference — opening the modal
                // would post actionId=undefined and bury the real refusal message.
                if (!isSuccessfulResponse(response)) {
                    displayToaster('Request failed', response.responseDescription, 'error');
                    return;
                }
                $('#approvalActionIdInput').val(response.actionId);
                $('#approvalReferenceInput').val(response.reference);

                // The modal is shared across the three verbs — title it with the one being decided.
                $('#stpApprovalTitle').text('Approve ' + ({
                    RESUBMIT: 'Resubmission',
                    REPAIR: 'Repair',
                    REPROCESS: 'Reprocess'
                }[currentAction.actionType] || 'Request'));

                // An approver with 2FA switched off gets no code - asking for one they will
                // never receive strands the approval. The code boxes are also DISABLED when
                // hidden: they are required fields, and a hidden required field blocks the
                // form's native submit (the no-2FA dead-end bug class).
                if (response.twoFactorAuthEnabled) {
                    $('#stpVerificationCodeSpan').text(response.reference);
                    $('#stpAuthInputDisplayDiv input').prop('disabled', false);
                    toggleElementsVisibility(['stpAuthReferenceDisplayDiv', 'stpAuthInputDisplayDiv'], true);
                    toggleElementVisibility('stpNoAuthDisplayDiv');
                } else {
                    $('#stpAuthInputDisplayDiv input').prop('disabled', true);
                    toggleElementsVisibility(['stpAuthReferenceDisplayDiv', 'stpAuthInputDisplayDiv']);
                    toggleElementVisibility('stpNoAuthDisplayDiv', true);
                }

                $('#stpApprovalModal').modal('show');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong starting the approval');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#approveActionBtn'));
            }
        });
    },

    // A fresh verification code, same or alternate channel — the modal stays open, only the
    // reference refreshes.
    resendToken: (alternateChannel) => {
        disableFormSubmit(true, $('#stpResendTokenBtn'));
        disableFormSubmit(true, $('#stpResendTokenAltBtn'));
        $.ajax({
            type: 'POST',
            url: alternateChannel
                ? '/api/back-office/stp/message-actions/resendToken/alternateChannel'
                : '/api/back-office/stp/message-actions/resend-token',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: $('#approvalActionIdInput').val(),
                reference: $('#approvalReferenceInput').val()
            }),
            success: function (response) {
                $('#approvalActionIdInput').val(response.actionId);
                $('#approvalReferenceInput').val(response.reference);
                $('#stpVerificationCodeSpan').text(response.reference);
                // The old code is dead the moment a new one is issued — leaving it in the boxes
                // means the next digit typed lands on top of it and the approval fails again.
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
                disableFormSubmit(false, $('#stpResendTokenBtn'));
                disableFormSubmit(false, $('#stpResendTokenAltBtn'));
            }
        });
    },

    approve: () => {
        disableFormSubmit(true, $('#approveSubmitBtn'));
        disableFormSubmit(true, $('#approveCloseBtn'));
        $.ajax({
            type: 'POST',
            url: '/api/back-office/stp/message-actions/approve',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: $('#approvalActionIdInput').val(),
                reference: $('#approvalReferenceInput').val(),
                token: $('#authCodeInput').val()
            }),
            success: function (action) {
                // The DECISION succeeded; the upstream call decides which story to tell.
                const completedText = {
                    RESUBMIT: 'The message is re-queued for the next release run',
                    REPAIR: 'The corrections were applied and the settlement retry is queued',
                    REPROCESS: 'The settlement retry is queued'
                }[action.actionType] || 'The request has been completed';
                if (action.status === 'COMPLETED') {
                    displayToaster('Request approved', completedText, 'success');
                } else if (action.status === 'FAILED') {
                    displayToaster('Approved, but the upstream call failed',
                        action.failureMessage || 'trustlink refused the request — raise a fresh request', 'error');
                } else {
                    displayToaster('Approval recorded', 'Further approval is still required', 'success');
                }
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong approving the request');
                displayToaster('Approval failed', message, 'error');
                // A rejected code is spent — leaving it in the boxes means the retry types on top
                // of it and fails again.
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
            url: '/api/back-office/stp/message-actions/reject',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: currentAction.id, message: reason}),
            success: function () {
                displayToaster('Request rejected', 'The maker has been notified', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong rejecting the request');
                displayToaster('Rejection failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#rejectSubmitBtn'));
                disableFormSubmit(false, $('#rejectCloseBtn'));
            }
        });
    },

    cancel: () => {
        disableFormSubmit(true, $('#cancelActionBtn'));
        $.ajax({
            type: 'POST',
            url: `/api/back-office/stp/message-actions/${encodeURIComponent(currentAction.id)}/cancel`,
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Request cancelled', 'You can raise a new request at any time', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong cancelling the request');
                displayToaster('Cancellation failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#cancelActionBtn'));
            }
        });
    }
}

const helpers = {
    // A persistent panel, not just a toast: a bad or stale link would otherwise leave a blank page
    // once the toast auto-dismisses, with nothing to explain why.
    showError: (message) => {
        toggleElementVisibility('messageLoading');
        toggleElementVisibility('messageDetails');
        $('#messageErrorText').text(message);
        toggleElementVisibility('messageError', true);
    },
    // Badges and humanising come from stp-common.js (stpBadges) — the list and this page must
    // never describe the same message differently, so the rendering lives in one shared place.
    humanize: (value) => stpBadges.humanize(value),
    hasText: (value) => !isNullOrUndefined(value) && String(value).trim() !== '',
    // The repair whitelist's wire names, humanised — the keys are camelCase, which
    // humanize() (an underscore swap) cannot read.
    repairFieldLabel: (field) => ({
        beneficiaryAccount: 'Beneficiary account',
        beneficiaryName: 'Beneficiary name',
        paymentNarration: 'Narration'
    }[field] || helpers.humanize(field)),
    // One line naming the failure a reprocess retries — the modal and the checker panel share it.
    originalFailureText: (message) => {
        const parts = [message.responseCode, message.responseDescription]
            .filter(helpers.hasText).map(value => String(value).trim());
        return 'Original failure: ' + (parts.length === 0 ? 'none recorded' : parts.join(' — '));
    },
    // The checker-facing panel detail per verb. REPAIR renders current→proposed (the repair has
    // not been applied yet, so "before" IS the message's current value); REPROCESS names the
    // failure being retried. Other verbs render nothing.
    pendingActionDetail: (action, message) => {
        if (action.actionType === 'REPROCESS') {
            return `<div class="alert alert-soft-secondary small mb-3">No changes — settlement retry.
                    ${escapeHtml(helpers.originalFailureText(message))}</div>`;
        }
        if (action.actionType !== 'REPAIR' || !helpers.hasText(action.proposedChanges)) {
            return '';
        }
        let changes;
        try {
            changes = JSON.parse(action.proposedChanges);
        } catch (e) {
            return '';
        }
        const current = {
            beneficiaryAccount: message.beneficiaryAccount,
            beneficiaryName: message.beneficiaryName,
            paymentNarration: message.paymentNarration
        };
        const rows = Object.keys(changes).map(function (field) {
            const was = helpers.hasText(current[field]) ? String(current[field]) : '-';
            const now = helpers.hasText(changes[field]) ? String(changes[field]) : '-';
            return `<tr>
                        <td class="text-muted">${escapeHtml(helpers.repairFieldLabel(field))}</td>
                        <td>${escapeHtml(was)}</td>
                        <td class="fw-semibold">${escapeHtml(now)}</td>
                    </tr>`;
        }).join('');
        return `<div class="table-responsive mb-3">
                    <table class="table table-sm table-borderless small mb-0">
                        <thead><tr><th></th><th class="text-muted fw-normal">Current</th>
                        <th class="text-muted fw-normal">Proposed</th></tr></thead>
                        <tbody>${rows}</tbody>
                    </table>
                </div>`;
    },
    initials: (value) => {
        if (!helpers.hasText(value)) {
            return '?';
        }
        return String(value).trim().split(/\s+/).map(word => word[0]).slice(0, 2).join('').toUpperCase();
    },
    // The hero badge line, in one place so the async held-notice read can repaint it once the
    // business-day answer arrives (see events.loadHeldNotice).
    renderBadges: (message) => {
        if (isNullOrUndefined(message)) {
            return;
        }
        const received = isNullOrUndefined(message.created)
            ? '' : `<span class="ms-2 text-muted small"><i class="bi-calendar-week"></i> ${moment(message.created).format("DD MMM YYYY HH:mm")}</span>`;
        $('#messageBadges').html(
            stpBadges.statusBadge(message.status, message.direction, message.resubmitCount, gateClosed)
            + stpBadges.directionBadge(message.direction, 'ms-2') + received);
    },
    // Hero parties in MT103 order (:50K: -> :59:) - that IS the direction the money moves,
    // whether the message is inbound or outbound. The BIC rides the sub-line so a SWIFT-fluent
    // reader has it at a glance while everyone else leads with the bank's NAME.
    renderParties: (message) => {
        const party = (tone, headline, person, account, bic) => {
            const sub = [person, account, bic].filter(helpers.hasText).map(escapeHtml).join(' · ');
            return `<div class="d-flex align-items-center gap-2">
                        <span class="avatar avatar-sm avatar-soft-${tone} avatar-circle">
                            <span class="avatar-initials">${escapeHtml(helpers.initials(headline))}</span>
                        </span>
                        <div>
                            <span class="d-block fw-semibold text-dark">${escapeHtml(headline)}</span>
                            ${sub === '' ? '' : `<span class="d-block small text-muted">${sub}</span>`}
                        </div>
                    </div>`;
        };

        const fromName = helpers.hasText(message.senderBankName) ? message.senderBankName
            : (helpers.hasText(message.senderName) ? message.senderName : 'Sender');
        const toName = helpers.hasText(message.beneficiaryBankName) ? message.beneficiaryBankName
            : (helpers.hasText(message.beneficiaryName) ? message.beneficiaryName : 'Beneficiary');

        $('#messageParties').html(
            party('secondary', fromName,
                    helpers.hasText(message.senderBankName) ? message.senderName : null,
                    message.senderAccount, message.senderBankSwiftCode)
            + '<i class="bi-arrow-right fs-3 text-muted"></i>'
            + party('primary', toName,
                    helpers.hasText(message.beneficiaryBankName) ? message.beneficiaryName : null,
                    message.beneficiaryAccount, message.beneficiaryBankSwiftCode));
    },
    // The references other systems answer to, one click to copy. data-copy-value is set with
    // .attr() AFTER the HTML is parsed: escapeHtml() leaves quotes alone, so a quote inside an
    // attribute would otherwise break out of it.
    renderReferenceChips: (message) => {
        const chips = [
            ['Reference', message.paymentReference],
            // UETR spelt out for non-SWIFT readers: it is the payment's tracking id across banks.
            ['Tracking ID (UETR)', message.systemReference],
            ['Settlement ref', message.settlementReference]
        ].filter(chip => helpers.hasText(chip[1]));

        const copyValues = chips.map(chip => String(chip[1]));
        $('#messageReferenceChips').html(chips.map(chip =>
            `<span class="badge bg-soft-secondary text-dark fw-normal">
                <span class="text-muted me-1">${escapeHtml(chip[0])}</span>
                <code>${escapeHtml(String(chip[1]))}</code>
                <a href="javascript:;" class="copy-id-btn link-secondary ms-1"
                   title="Copy ${escapeHtml(chip[0].toLowerCase())}"
                   aria-label="Copy ${escapeHtml(chip[0].toLowerCase())}"><i class="bi-clipboard"></i></a>
            </span>`).join(''));
        $('#messageReferenceChips .copy-id-btn').each(function (index) {
            $(this).attr('data-copy-value', copyValues[index]);
        });
    },
    // The journey rail (SWIFT-gpi tracker idiom): chronological top-to-bottom, one step per
    // timeline event. Tones mirror the status badges so the two always agree.
    journeyStepMeta: (eventType) => {
        switch (eventType) {
            case 'SETTLED':
                return {tone: 'success', icon: 'bi-check-lg'};
            case 'FAILED':
                return {tone: 'danger', icon: 'bi-x-lg'};
            case 'ERROR':
                return {tone: 'danger', icon: 'bi-exclamation-lg'};
            case 'SUBMITTED':
                return {tone: 'info', icon: 'bi-send'};
            case 'RESUBMIT_QUEUED':
            case 'REPROCESS_QUEUED':
                return {tone: 'warning', icon: 'bi-arrow-repeat'};
            case 'REPAIRED':
                return {tone: 'info', icon: 'bi-wrench-adjustable'};
            default:
                return {tone: 'secondary', icon: 'bi-plus-lg'};
        }
    },
    // A repair event carries before/after JSON snapshots - the checker-facing diff. Parsed
    // defensively: malformed JSON renders nothing rather than breaking the page.
    eventDiffTable: (event) => {
        if (isNullOrUndefined(event.beforeValues) || isNullOrUndefined(event.afterValues)) {
            return '';
        }
        let before, after;
        try {
            before = JSON.parse(event.beforeValues);
            after = JSON.parse(event.afterValues);
        } catch (e) {
            return '';
        }
        // Union of both key sets: a clearing repair can leave a field in before but not after
        // (or vice versa), and a diff that silently drops a row understates the change.
        const fields = Object.keys(before).concat(Object.keys(after).filter(field => !(field in before)));
        const rows = fields.map(function (field) {
            const was = isNullOrUndefined(before[field]) ? '-' : String(before[field]);
            const now = isNullOrUndefined(after[field]) ? '-' : String(after[field]);
            return `<tr>
                        <td class="text-muted">${escapeHtml(helpers.repairFieldLabel(field))}</td>
                        <td>${escapeHtml(was)}</td>
                        <td>${escapeHtml(now)}</td>
                    </tr>`;
        }).join('');
        return `<div class="table-responsive mt-2">
                    <table class="table table-sm table-borderless small mb-0">
                        <thead><tr><th></th><th class="text-muted">Before</th><th class="text-muted">After</th></tr></thead>
                        <tbody>${rows}</tbody>
                    </table>
                </div>`;
    },
    // One journey step's HTML — icon, title, time, then the optional detail/people/diff lines.
    journeyStep: (meta, title, time, lines) => {
        const stamp = isNullOrUndefined(time) ? '' : moment(time).format("DD MMM YYYY HH:mm");
        return `<li class="step-item">
                    <div class="step-content-wrapper">
                        <span class="step-icon step-icon-xs step-icon-soft-${meta.tone}">
                            <i class="${meta.icon}"></i>
                        </span>
                        <div class="step-content">
                            <div class="d-flex justify-content-between align-items-center gap-3">
                                <h5 class="mb-0">${title}</h5>
                                <span class="text-muted small text-nowrap">${escapeHtml(stamp)}</span>
                            </div>
                            ${lines.join('')}
                        </div>
                    </div>
                </li>`;
    },
    journeyEventStep: (event) => {
        // Maker/checker line only when someone acted - system events carry neither.
        const people = [];
        if (helpers.hasText(event.actor)) {
            people.push(`Initiated by ${escapeHtml(event.actor)}`);
        }
        if (helpers.hasText(event.checker)) {
            people.push(`Approved by ${escapeHtml(event.checker)}`);
        }
        return helpers.journeyStep(helpers.journeyStepMeta(event.eventType),
                escapeHtml(humanizeWithAcronyms(event.eventType)), event.created, [
            helpers.hasText(event.details)
                    ? `<p class="text-dark small mb-0">${escapeHtml(event.details)}</p>` : '',
            people.length === 0 ? '' : `<p class="text-muted small mb-0">${people.join(' · ')}</p>`,
            helpers.eventDiffTable(event)
        ]);
    },
    // A DECIDED local request — rejected, cancelled, or approved-but-failed-upstream. The upstream
    // timeline records none of these, so without this step the outcome (and the checker's reason)
    // vanishes from the page on the very reload that decided it. COMPLETED requests are skipped:
    // the upstream timeline already tells that story as its own event.
    decidedActionStep: (action) => {
        const verb = humanizeWithAcronyms(action.actionType);
        const meta = {
            REJECTED:  {tone: 'danger', icon: 'bi-x-lg', title: `${verb} request rejected`},
            FAILED:    {tone: 'danger', icon: 'bi-exclamation-triangle',
                        title: `${verb} approved — upstream call failed`},
            CANCELLED: {tone: 'secondary', icon: 'bi-arrow-counterclockwise',
                        title: `${verb} request cancelled`}
        }[action.status];
        return helpers.journeyStep(meta, escapeHtml(meta.title), action.updated || action.created, [
            // failureMessage holds the checker's rejection reason or the friendly upstream error.
            helpers.hasText(action.failureMessage)
                    ? `<p class="text-dark small mb-0">${escapeHtml(action.failureMessage)}</p>` : '',
            helpers.hasText(action.makerName)
                    ? `<p class="text-muted small mb-0">Initiated by ${escapeHtml(action.makerName)}</p>` : ''
        ]);
    },
    // A LOCAL step for a request trustlink has not been told about yet (pending approval). Always
    // last: a pending request is the newest thing that has happened to the message.
    pendingActionStep: (action) => {
        return helpers.journeyStep({tone: 'warning', icon: 'bi-hourglass-split'},
                `${escapeHtml(humanizeWithAcronyms(action.actionType))} requested — awaiting approval`,
                action.created, [
            helpers.hasText(action.reason)
                    ? `<p class="text-dark small mb-0">${escapeHtml(action.reason)}</p>` : '',
            helpers.hasText(action.makerName)
                    ? `<p class="text-muted small mb-0">Initiated by ${escapeHtml(action.makerName)}</p>` : ''
        ]);
    },
    // Composes the whole rail from whatever has arrived: upstream events and decided local
    // requests merged chronologically, the pending request (if any) appended last. Re-run on each
    // source's arrival — idempotent, so the three AJAX reads may land in any order.
    renderJourney: () => {
        const at = (value) => isNullOrUndefined(value) ? 0 : moment(value).valueOf();
        const steps = (journeyEvents || []).map(event =>
                ({time: at(event.created), html: helpers.journeyEventStep(event)}));

        actionHistory
                .filter(action => ['REJECTED', 'FAILED', 'CANCELLED'].includes(action.status))
                .forEach(action => steps.push({time: at(action.updated || action.created),
                        html: helpers.decidedActionStep(action)}));

        steps.sort((a, b) => a.time - b.time);

        if (!isNullOrUndefined(currentAction)) {
            steps.push({html: helpers.pendingActionStep(currentAction)});
        }

        // Empty is normal for messages created before the timeline existed - events are not backfilled.
        if (steps.length === 0) {
            toggleElementVisibility('messageJourney');
            toggleElementVisibility('messageJourneyEmpty', true);
            return;
        }
        toggleElementVisibility('messageJourneyEmpty');
        toggleElementVisibility('messageJourney', true);
        $('#messageJourney').html(steps.map(step => step.html).join(''));
    },
    // Annotated MT103: block headers, the UETR, then each :4: tag with its meaning. Returns null
    // when the text does not parse as an MT103 - the caller then falls back to the raw view.
    parseMt103: (raw) => {
        try {
            const rows = [];
            const basicHeader = raw.match(/\{1:([^}]*)\}/);
            if (basicHeader) {
                rows.push({tag: '{1:}', label: 'Basic header — sending institution', value: basicHeader[1]});
            }
            const appHeader = raw.match(/\{2:([^}]*)\}/);
            if (appHeader) {
                rows.push({tag: '{2:}', label: 'Application header — message type / receiver', value: appHeader[1]});
            }
            const uetr = raw.match(/\{121:([^}]*)\}/);
            if (uetr) {
                rows.push({tag: '{121:}', label: 'UETR — unique end-to-end transaction reference', value: uetr[1]});
            }

            const textBlock = raw.match(/\{4:\s*([\s\S]*?)-\}/);
            if (textBlock) {
                let current = null;
                textBlock[1].split(/\r?\n/).forEach(function (line) {
                    const tagged = line.match(/^:([0-9]{2}[A-Z]?):(.*)$/);
                    if (tagged) {
                        if (current) {
                            rows.push(current);
                        }
                        current = {tag: `:${tagged[1]}:`, label: MT103_TAGS[tagged[1]] || '', value: tagged[2]};
                    } else if (current && line.trim() !== '') {
                        // Continuation lines belong to the tag above (35-char wrapped fields).
                        current.value += '\n' + line;
                    }
                });
                if (current) {
                    rows.push(current);
                }
            }
            return rows.length > 0 ? rows : null;
        } catch (e) {
            return null;
        }
    },
    // The banks this row already knows by name, keyed on the first 8 BIC characters (a BIC8
    // matches its BIC11 form) - so the annotated view can translate codes ops shouldn't need
    // to memorise.
    knownBanks: (message) => {
        return [
            [message.senderBankSwiftCode, message.senderBankName],
            [message.beneficiaryBankSwiftCode, message.beneficiaryBankName]
        ].filter(pair => helpers.hasText(pair[0]) && helpers.hasText(pair[1]))
         .map(pair => [String(pair[0]).substring(0, 8), pair[1]]);
    },
    renderMt103: (message) => {
        const hasRawMessage = helpers.hasText(message.rawMessage);
        toggleElementVisibility('rawMessageActions', hasRawMessage);

        // .text() on purpose: the raw MT103 is attacker-influenced upstream content.
        $('#messageRawMessage').text(hasRawMessage
            ? message.rawMessage : 'The raw message was not stored for this message.');

        const annotated = hasRawMessage ? helpers.parseMt103(message.rawMessage) : null;
        if (isNullOrUndefined(annotated)) {
            // Nothing to annotate - show the raw pane alone, no toggle to a dead tab.
            toggleElementVisibility('mt103ViewToggle');
            toggleElementVisibility('messageAnnotated');
            toggleElementVisibility('messageRawWrapper', true);
            return;
        }

        // A row whose value carries a BIC we know gets the bank's NAME appended - the BIC stays
        // (it is the authoritative value) but nobody has to know CBZIZWHX by heart.
        const banks = helpers.knownBanks(message);
        $('#messageAnnotated').html(annotated.map(function (row) {
            const bank = banks.find(pair => String(row.value).includes(pair[0]));
            return `<li class="list-group-item py-2">
                <div class="d-flex gap-3">
                    <code class="text-nowrap">${escapeHtml(row.tag)}</code>
                    <div class="flex-grow-1 min-w-0">
                        ${row.label === '' ? ''
                            : `<span class="d-block small text-muted">${escapeHtml(row.label)}</span>`}
                        <span class="d-block text-dark"
                              style="white-space: pre-wrap; word-break: break-word;">${escapeHtml(row.value)}${
                                isNullOrUndefined(bank) ? ''
                                    : ` <span class="text-muted">(${escapeHtml(bank[1])})</span>`}</span>
                    </div>
                </div>
            </li>`;
        }).join(''));

        toggleElementVisibility('mt103ViewToggle', true);
        toggleElementVisibility('messageAnnotated', true);
        toggleElementVisibility('messageRawWrapper');
    },
    renderMessage: (message) => {
        if (isNullOrUndefined(message)) {
            helpers.showError('That STP message could not be found.');
            displayToaster('Request failed', 'That STP message could not be found.', 'error');
            return;
        }

        currentMessage = message;

        $('#messageReference').text(message.paymentReference || message.id);

        // Hero: parties, amount, badges, reference chips.
        helpers.renderParties(message);
        $('#messageAmount').text(isNullOrUndefined(message.amount)
            ? '' : formatAmount(message.amount, message.currency));
        helpers.renderBadges(message);
        helpers.renderReferenceChips(message);

        // A held outbound payment should say so - this is the "where is this payment?" answer.
        if (message.direction === 'OUTBOUND' && message.status === 'PENDING') {
            events.loadHeldNotice();
        }

        journeyEvents = message.events;
        helpers.renderJourney();
        events.loadActionHistory(message.id);
        helpers.renderMt103(message);
        actions.load(message);

        // Everything else, grouped the way a payments person reads an MT103. EMPTY FIELDS ARE
        // SKIPPED and short fields sit TWO to a row (the label-over-value idiom detail pages use
        // elsewhere) - completeness without the noise or the scroll. Long free-text fields
        // (narration, addresses, response text) take a full row so they never squash. Each
        // field's copy target is the RAW value (what other systems accept), not the display
        // formatting. References live in the hero chips, not here.
        // Field shape: [label, displayValue, rawCopyValue|null, wide?]
        const groups = [
            ['Payment', [
                ['Value date', isNullOrUndefined(message.valueDate) ? null : moment(message.valueDate).format("DD MMM YYYY"), message.valueDate],
                ['Message type', message.messageType],
                ['Type', helpers.humanize(message.type)],
                ['Bank operation code', message.bankOperationCode],
                ['Details of charges', message.detailsOfCharges],
                ['Narration', message.paymentNarration, null, true]
            ]],
            ['Sender', [
                ['Name', message.senderName],
                ['Account', message.senderAccount],
                ['Bank', message.senderBankName],
                ['Bank BIC', message.senderBankSwiftCode],
                ['Address', message.senderAddress, null, true]
            ]],
            ['Beneficiary', [
                ['Name', message.beneficiaryName],
                ['Account', message.beneficiaryAccount],
                ['Bank', message.beneficiaryBankName],
                ['Bank BIC', message.beneficiaryBankSwiftCode],
                ['Address', message.beneficiaryAddress, null, true]
            ]],
            ['Processing', [
                ['Response code', message.responseCode],
                ['File name', message.fileName],
                ['Received', isNullOrUndefined(message.created) ? null : moment(message.created).format("DD MMM YYYY HH:mm")],
                ['Response', message.responseDescription, null, true]
            ]]
        ];

        const copyValues = [];
        const rows = groups.map(function (group) {
            const cells = group[1]
                    .filter(field => helpers.hasText(field[1]))
                    .map(function (field) {
                        copyValues.push(String(field.length > 2 && !isNullOrUndefined(field[2]) ? field[2] : field[1]));
                        return `<div class="${field[3] === true ? 'col-12' : 'col-sm-6'}">
                                    <span class="text-secondary d-block small">${escapeHtml(field[0])}</span>
                                    <span class="text-dark">${escapeHtml(String(field[1]))}<a href="javascript:;"
                                        class="copy-id-btn link-secondary ms-2"
                                        title="Copy ${escapeHtml(field[0].toLowerCase())}"
                                        aria-label="Copy ${escapeHtml(field[0].toLowerCase())}"><i class="bi-clipboard"></i></a></span>
                                </div>`;
                    }).join('');

            if (cells === '') {
                return '';
            }
            return `<li class="list-group-item bg-light">
                        <span class="text-cap small mb-0">${escapeHtml(group[0])}</span>
                    </li>
                    <li class="list-group-item">
                        <div class="row g-3">${cells}</div>
                    </li>`;
        }).join('');

        $('#messageFields').html(rows);
        $('#messageFields .copy-id-btn').each(function (index) {
            $(this).attr('data-copy-value', copyValues[index]);
        });

        toggleElementVisibility('messageLoading');
        toggleElementVisibility('messageError');
        toggleElementVisibility('messageDetails', true);
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.onClickEvents();
    setup.modalEvents();
    // Wires the shared six-box OTP row (fragments/otp-input) into #authCodeInput.
    if (typeof initializeOtpEvents === 'function') {
        initializeOtpEvents();
    }
    setup.loadData();
});
