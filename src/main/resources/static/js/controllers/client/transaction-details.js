let tranAuthorizationModal, verificationCodeSpan, approveTranForm, rejectTranForm, authSpinnerText;
let authInputText, actionIdHiddenInput, tokenReferenceHiddenInput, tranResponseMessageHeader, tranReferenceHeader;
let twoStepCodeInput1, authCodeInput, rejectionMessageInput;
let authHeader, deliveryChannelSpan;

// Whether THIS approval issued a verification code. Read on the failure path, which cannot ask the
// DOM: the submit handler has already hidden the OTP panel by the time an error comes back.
let twoFactorAuthRequired = false;

const setup = {
    bindUI: () => {
        tranAuthorizationModal = $('#tranAuthorizationModal');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        authSpinnerText = $('#authSpinnerText');
        authInputText = $('#authInputText');
        approveTranForm = $('#approveTranForm');
        rejectTranForm = $('#rejectTranForm');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
        rejectionMessageInput = $('#rejectionMessageInput');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        authHeader = $('#authHeader');
    },
    initializeStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        })
    },
    onClickEvents: () => {
        $(document).on('click', '.cancelTranBtn', function () {
            confirmationPrompt(events.cancelTransaction, 'Cancel Transaction');
        });

        $(document).on('click', '.resentTokenBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            approveTranForm.removeClass('was-validated');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken(false);
        });

        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            approveTranForm.removeClass('was-validated');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken(true);
        });

        $(document).on('click', '.downloadTranConfirmationBtn', function () {
            events.downloadTranConfirmation();
        });

        $(document).on('click', '.initiateAuthorizationTranBtn', function () {
            events.initiateTransaction();
            tranAuthorizationModal.modal('show');
        });
    },
    onFormSubmit: () => {
        approveTranForm.submit(function (ev) {
            if (isElementVisible('authReferenceDisplayDiv') && isElementVisible('authInputDisplayDiv')) {
                if (ev.target.checkValidity()) {
                    ev.preventDefault();
                    helper.resetAuthInputHelperText();
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    events.approveTransaction();

                } else {
                    authInputText.text("Enter complete verification code");
                    toggleElementVisibility('authInputTextDiv', true);
                }
            } else {
                toggleElementsVisibility(['noAuthDisplayDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                events.approveTransaction();
                }
            }
        );
        rejectTranForm.submit(function (ev) {
            ev.preventDefault();

            if (ev.target.checkValidity()) {
                events.rejectTransaction();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        tranAuthorizationModal.on('hidden.bs.modal', function (e) {
            authInputText.text("");
            $('.code-input').val('');
            approveTranForm.removeClass('was-validated');
            toggleElementVisibility('authInputTextDiv');
            toggleProperty('authorizeTranBtn', 'disabled', 'disabled', true);
            toggleElementVisibility('authProcessingDisplayDiv', true);
            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'noAuthDisplayDiv']);
            toggleElementVisibility('authSpinnerDiv', true);
            manageElementClass(authSpinnerText, 'text-primary', true);
            manageElementClass(authSpinnerText, 'text-danger');
            authSpinnerText.text("Processing...");
            authHeader.text("Processing Request");   // failure path retitles — restore the default
            twoFactorAuthRequired = false;           // re-read from the next initiate, never carried over
        })
    },
    initializeUtils: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });
    }
}

const events = {
    cancelTransaction: () => {
        let URL = '/api/client/transaction/cancel';
        let httpMethod = 'POST';
        const successNote = 'Transaction was successfully cancelled';
        const cancelTranRequest = helper.getActionRequest();

        if (!isNullOrUndefined(cancelTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(cancelTranRequest),
                beforeSend: function () {
                    toggleElementVisibility('requestProcessingDiv', true);
                    toggleElementVisibility('tranOptionsDiv');
                },
                success: function () {
                    displayToaster('Request processed', successNote, 'success');
                    reloadPage();
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to cancel transaction.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (data) {
                    toggleElementVisibility('requestProcessingDiv');
                }
            });
        }
    },
    downloadTranConfirmation: () => {
        let url = `/api/client/transaction/${transactionId}/report`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    initiateTransaction: () => {
        let URL = '/api/client/transaction/initiate/approval';
        let httpMethod = 'POST';
        const tranRequest = helper.getActionRequest();

        if (!isNullOrUndefined(tranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(tranRequest),
                beforeSend: function (msg) {
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);

                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('authorizeTranBtn', 'disabled');

                        twoFactorAuthRequired = !!response.twoFactorAuthEnabled;

                        if (response.twoFactorAuthEnabled) {
                            authHeader.text("2-Step Transaction Authorization");
                            verificationCodeSpan.text(response.reference);
                            deliveryChannelSpan.text(response.deliveryChannel);
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                            twoStepCodeInput1.focus();
                        } else {
                            authHeader.text("Transaction Authorization");
                            toggleElementsVisibility(['noAuthDisplayDiv'], true);
                        }
                    } else {
                        // Terminal failure — stop the spinner and retitle so the modal
                        // doesn't keep signalling "in progress" under the error text
                        toggleElementVisibility('authSpinnerDiv');
                        authHeader.text("Request Failed");
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    toggleElementVisibility('authSpinnerDiv');
                    authHeader.text("Request Failed");
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    const message = getSafeErrorMessage(xhr, 'Failed to initiate approval.');
                    authSpinnerText.text(message);
                    displayToaster('Request failed', message, 'error');
                }
            });
        }
    },
    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/client/transaction/resendToken';

        if (useAlternateChannel) {
            URL = '/api/client/transaction/resendToken/alternateChannel';
        }

        let httpMethod = 'POST';
        const resendAuthTokenRequest = helper.getResendAuthTokenRequest();

        if (!isNullOrUndefined(resendAuthTokenRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(resendAuthTokenRequest),
                beforeSend: function (msg) {
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                    toggleProperty('transferFinishBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        displayToaster('Request processed', response.responseDescription, 'success');

                        if (useAlternateChannel) {
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                        }

                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to resend code.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (response) {
                    toggleProperty('transferFinishBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                    twoStepCodeInput1.focus();
                }
            });
        }
    },
    approveTransaction: () => {
        let URL = '/api/client/transaction/approve';
        let httpMethod = 'POST';
        const approveTranRequest = helper.getTransactionApprovalRequest();

        if (!isNullOrUndefined(approveTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(approveTranRequest),
                beforeSend: function (msg) {
                    toggleProperty('authorizeTranBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    toggleElementVisibility('authorizeTranBtn');

                    if (isSuccessfulResponse(response)) {
                        tranReferenceHeader.text(`Reference: ${response.reference}`);
                        tranResponseMessageHeader.text("Your transfer was successful!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranProofOfPaymentParagraph', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else if (isResponseCode(response, '01')) {
                        tranReferenceHeader.text(response.responseDescription);
                        tranResponseMessageHeader.text("Your transfer is partially approved")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranSuccessImageDiv', 'tranReferenceHeader'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else if (isStillProcessingResponse(response)) {
                        tranReferenceHeader.text(`Reference: ${response.reference}`);
                        tranResponseMessageHeader.text("Your transfer is being processed. Do not send it again; this page will show the result.")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranReferenceHeader'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else {
                        tranResponseMessageHeader.text(`Request failed: ${response.responseDescription}`)
                        toggleElementVisibility('tranResponseDisplayDiv', true);
                        toggleElementVisibility('tranProcessingDisplayDiv');
                    }

                    reloadPage();
                },
                error: function (xhr) {
                    helper.resetAuthInputTextBox();
                    const message = getSafeErrorMessage(xhr, 'Transaction approval failed.');
                    toggleProperty('authorizeTranBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');

                    if (twoFactorAuthRequired) {
                        authInputText.text(message);
                        manageElementClass(authInputText, 'text-danger', true);
                        toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
                    } else {
                        // No code was ever sent, so showing the six boxes would ask for something that
                        // does not exist and leave the user unable to retry. Restore the panel they had
                        // and report the failure where they can actually see it — authInputText lives
                        // INSIDE the OTP panel, so it is invisible on this branch.
                        toggleElementsVisibility(['noAuthDisplayDiv'], true);
                        displayToaster('Request failed', message, 'error');
                    }
                }
            });
        }
    },
    rejectTransaction: () => {
        let URL = '/api/client/transaction/reject';
        let httpMethod = 'POST';
        const rejectTranRequest = helper.getTranRejectionRequest();

        if (!isNullOrUndefined(rejectTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(rejectTranRequest),
                beforeSend: function () {
                    $('#rejectTranModal').modal('hide');
                    toggleElementVisibility('requestProcessingDiv', true);
                    toggleElementVisibility('tranOptionsDiv');
                },
                success: function (response) {
                    if (isResponseCode(response, '02')) {
                        displayToaster('Request processed', response.responseDescription, 'success');
                        reloadPage();
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                        // Restore the action buttons hidden in beforeSend so the user can retry.
                        toggleElementVisibility('tranOptionsDiv', true);
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to reject transaction.');
                    displayToaster('Request failed', message, 'error');
                    toggleElementVisibility('tranOptionsDiv', true);
                },
                complete: function (data) {
                    toggleElementVisibility('requestProcessingDiv');
                }
            });
        }
    },
}

const helper = {
    getActionRequest: () => {
        return {
            requestId: transactionId
        }
    },
    getResendAuthTokenRequest: () => {
        return {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        }
    },
    getTransactionApprovalRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val()
        }
    },
    getTranRejectionRequest: () => {
        return {
            requestId: !isNullOrUndefined(batchId) ? batchId : transactionId,
            requestEntryId: !isNullOrUndefined(batchId) ? transactionId : null,
            message: rejectionMessageInput.val(),
        }
    },
    resetAuthInputHelperText: () => {
        authInputText.text("");
        authSpinnerText.text("");
        toggleElementsVisibility(['authInputTextDiv', 'authSpinnerText']);
    },
    resetAuthInputTextBox: () => {
        $('.code-input').val('');
    }
}

// Tier-progression stepper for TIERED transactions. Fetched on page load; null context
// means the action is non-TIERED (silently hides the wrapper).
function loadTierContext() {

    $.ajax({
        url: '/api/client/approval-tiers/resource/' + transactionId + '/context',
        method: 'GET',
        success: function (ctx) {
            if (!ctx || !ctx.requiredLevel) return;
            renderTierStepper(ctx);
            toggleElementVisibility('tierStepperWrapper', true);
            // Server-computed eligibility (initiator / already acted / not in the right tier
            // group). Hide Approve and Reject so the user isn't walked through the whole 2FA
            // ceremony just to be refused at submit. Cancel stays — it is initiator-owned and
            // rendered separately.
            if (ctx.currentUserCanApprove === false) {
                toggleElementsVisibility(['initiateAuthorizationTranBtn', 'rejectTranBtn']);
            }
        }
    });
}

function renderTierStepper(ctx) {

    var $stepper = $('#tierStepper').empty();

    var required = ctx.requiredApprovals || 0;
    var approved = ctx.approvedCount || 0;
    var done = required > 0 && approved >= required;
    var levelName = ctx.requiredLevelName || ('Level ' + ctx.requiredLevel);

    // Required-authority badge: the single fact that determines who can sign this payment.
    var $level = $('<div class="mb-2"/>');
    $level.append($('<span class="badge bg-soft-primary text-primary"/>').html(
            '<i class="bi-shield-check me-1"></i>' +
            $('<span/>').text('Requires ' + levelName + ' approval').prop('outerHTML')));
    $stepper.append($level);

    // Plain-language note addressed to the signed-in user (who is part of this organisation).
    $stepper.append($('<div class="small text-muted mb-3"/>').text(
            'Needs ' + required + ' approval' + (required === 1 ? '' : 's')
            + ' from ' + levelName + ' or a higher approval level.'));

    // Progress header + bar — one quorum, so a count + bar reads faster than a stepper.
    $stepper.append($('<div class="small fw-semibold mb-2"/>')
            .addClass(done ? 'text-success' : 'text-dark')
            .text(approved + ' of ' + required + ' approval' + (required === 1 ? '' : 's')
                    + (done ? ' — complete' : ' received')));
    var pct = required > 0 ? Math.min(100, Math.round(approved * 100 / required)) : 0;
    var $bar = $('<div class="progress mb-3" style="height: 6px;"/>');
    $bar.append($('<div class="progress-bar" role="progressbar"/>')
            .addClass(done ? 'bg-success' : 'bg-primary')
            .css('width', pct + '%')
            .attr('aria-valuenow', pct).attr('aria-valuemin', 0).attr('aria-valuemax', 100));
    $stepper.append($bar);

    // Who can sign: qualifying approvers (required level AND above), tinted by state so the
    // customer can read exactly who has acted. Hidden when the bank disables name exposure —
    // the qualifying COUNT still shows so progress stays meaningful.
    if (ctx.qualifyingApprovers && ctx.qualifyingApprovers.length) {
        $stepper.append($('<div class="text-muted small mb-1"/>').text('Who can approve'));
        var $chips = $('<div class="d-flex flex-wrap gap-2"/>');
        ctx.qualifyingApprovers.forEach(function (m) {
            var $chip = approverChip(m.name, m.status);
            if (m.levelName) {
                $chip.append($('<span class="text-muted ms-1"/>').text('· ' + m.levelName));
            }
            $chips.append($chip);
        });
        $stepper.append($chips);
    } else if (ctx.qualifyingApproverCount) {
        $stepper.append($('<div class="small text-muted"/>').text(
                ctx.qualifyingApproverCount + ' approver'
                + (ctx.qualifyingApproverCount === 1 ? ' is' : 's are') + ' authorised to action this.'));
    }

    var $events = $('#tierEventsList').empty();
    if (!ctx.events || !ctx.events.length) {
        $events.append($('<div class="small text-muted text-center py-2"/>').text('Awaiting first approval.'));
    }
    (ctx.events || []).forEach(function (e) {
        var ts = e.timestamp ? formatDate(e.timestamp) : '';
        var statusLabel = e.status.toLowerCase().replaceAll('_', ' ');
        var statusIcon = e.status === 'APPROVED' ? 'bi-check-circle-fill text-success'
                : e.status === 'REJECTED' ? 'bi-x-circle-fill text-danger'
                : 'bi-clock-history text-muted';
        var actorSuffix = e.authorityLevel != null ? ' (Level ' + e.authorityLevel + ')' : '';
        var $row = $('<div class="d-flex align-items-start py-2 border-bottom"/>');
        $row.append($('<div class="me-2 pt-1"/>').html('<i class="bi ' + statusIcon + '"></i>'));
        var $body = $('<div class="flex-grow-1 small"/>');
        $body.append($('<div/>').html(
                '<span class="text-muted">' + statusLabel + ' by</span> ' +
                $('<span class="fw-semibold"/>').text((e.actorName || '?') + actorSuffix).prop('outerHTML')));
        if (ts) $body.append($('<div class="text-muted"/>').text(ts));
        $row.append($body);
        $events.append($row);
    });
}


// Telegraphic transfers: back-office processing status for the sidebar. A missing review
// (404) just means the request has not been client-approved yet — stay hidden.
function loadTtReview() {

    $.ajax({
        url: '/api/client/transaction/' + transactionId + '/review',
        method: 'GET',
        success: function (review) {
            if (!review || !review.status) return;
            renderTtReview(review);
            toggleElementVisibility('telegraphicTransferReviewWrapper', true);
        },
        error: function (xhr) {
            // 404 is the expected not-yet-in-review case; anything else deserves a toast
            // instead of a silently missing Processing Status panel.
            if (xhr.status === 404) return;
            displayToaster('Request failed',
                getSafeErrorMessage(xhr, 'Failed to load the processing status'), 'error');
        }
    });
}

function renderTtReview(review) {

    var statusMap = {
        PENDING_PROCESSING: {label: 'Submitted for Processing', badge: 'bg-soft-info text-info'},
        PENDING_APPROVAL: {label: 'Submitted for Processing', badge: 'bg-soft-info text-info'},
        PENDING_CLIENT_ACTION: {label: 'Action Required', badge: 'bg-soft-warning text-warning'},
        // The client sees a single generic "in progress" label through both back-office approval steps —
        // the maker-checker internals are not exposed. "Processed" (not "Completed") is deliberate for an
        // international wire: the bank has sent the payment on SWIFT, but the beneficiary's credit depends
        // on correspondent banks downstream, so "Completed" would over-promise.
        APPROVED: {label: 'Submitted for Processing', badge: 'bg-soft-info text-info'},
        SETTLED: {label: 'Processed', badge: 'bg-soft-success text-success'},
        REJECTED: {label: 'Rejected', badge: 'bg-soft-danger text-danger'}
    };
    var display = statusMap[review.status]
        || {label: review.status.replaceAll('_', ' '), badge: 'bg-soft-secondary text-secondary'};

    $('#telegraphicTransferReviewStatusDiv').empty().append(
        $('<span/>').addClass('badge ' + display.badge).text(display.label));

    // Action-required panel: surface the latest message International Banking sent
    var events = review.reviewEvents || [];
    if (review.status === 'PENDING_CLIENT_ACTION') {
        var requests = events.filter(function (e) { return e.eventType === 'CLIENT_ACTION_REQUESTED'; });
        if (requests.length) {
            $('#telegraphicTransferActionRequiredMessage').text(requests[requests.length - 1].message || '');
        }
        toggleElementVisibility('telegraphicTransferActionRequiredDiv', true);
    } else {
        toggleElementVisibility('telegraphicTransferActionRequiredDiv', false);
    }

    var eventLabels = {
        OPENED: 'Submitted for processing',
        CLIENT_ACTION_REQUESTED: 'Information requested',
        RESUMED: 'Response received',
        REJECTED: 'Rejected',
        APPROVED: 'Approved by International Banking',
        SETTLED: 'Processed',
        NOTE: 'Note from International Banking'
    };

    var $timeline = $('#telegraphicTransferReviewTimeline').empty();
    events.forEach(function (e) {
        var $row = $('<div class="d-flex align-items-start py-2 border-bottom"/>');
        $row.append($('<div class="me-2 pt-1"/>').html('<i class="bi bi-circle-fill text-muted" style="font-size: 6px;"></i>'));
        var $body = $('<div class="flex-grow-1"/>');
        $body.append($('<div class="fw-semibold"/>').text(
            eventLabels[e.eventType] || e.eventType.replaceAll('_', ' ').toLowerCase()));
        if (e.message) {
            $body.append($('<div class="text-muted"/>').text(e.message));
        }
        if (e.created) {
            $body.append($('<div class="text-muted"/>').text(formatDate(e.created)));
        }
        $row.append($body);
        $timeline.append($row);
    });

    bindTtRespond();
}

// In-app reply to an information request: upload any documents first (deferred-complete, bound
// server-side by /respond), then post the message + session ids. Bound idempotently per render.
function bindTtRespond() {

    $('#telegraphicTransferRespondSubmitBtn').off('click').on('click', function () {

        var message = ($('#telegraphicTransferRespondMessage').val() || '').trim();
        if (!message) {
            displayToaster('Request failed', 'Please enter a response message', 'error');
            return;
        }

        var $btn = $(this);
        disableFormSubmit(true, $btn);

        var files = ($('#telegraphicTransferRespondFiles')[0] || {}).files || [];
        var uploads = [];
        for (var i = 0; i < files.length; i++) {
            uploads.push(uploadAttachment(files[i], 'TRANSACTION', null, 'TELEGRAPHIC_TRANSFER_RESPONSE', {deferComplete: true}));
        }

        $.when.apply($, uploads).then(function () {
            var results = uploads.length <= 1 ? (uploads.length ? [arguments[0]] : [])
                : Array.prototype.slice.call(arguments);
            var sessionIds = results.filter(Boolean).map(function (r) { return r.sessionId; });
            return $.ajax({
                url: '/api/client/transaction/' + transactionId + '/respond',
                method: 'POST',
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify({message: message, attachmentSessionIds: sessionIds})
            }).then(function () {
                results.filter(Boolean).forEach(function (r) {
                    if (r.fingerprint) localStorage.removeItem(r.fingerprint);
                });
            });
        }).done(function () {
            displayToaster('Request processed', 'Your response has been submitted to International Banking', 'success');
            reloadPage();
        }).fail(function (xhr) {
            disableFormSubmit(false, $btn);
            displayToaster('Request failed', getSafeErrorMessage(xhr, 'Could not submit your response'), 'error');
        });
    });
}

// Telegraphic transfers: supporting documents from the attachments subsystem.
function loadTtDocuments() {

    $.ajax({
        url: '/api/client/attachments',
        method: 'GET',
        data: {ownerType: 'TRANSACTION', ownerId: transactionId},
        success: function (attachments) {
            var $list = $('#telegraphicTransferDocumentsDetailList').empty();
            if (!attachments || !attachments.length) {
                toggleElementVisibility('telegraphicTransferDocumentsEmptyDiv', true);
                return;
            }
            attachments.forEach(function (doc) {
                // Block on phones, flex row on sm+ : the filename gets full width to wrap on mobile
                // and the buttons drop to a row beneath it, instead of squeezing name + 2 buttons
                // onto one narrow line.
                var $item = $('<li class="list-group-item px-0 d-sm-flex align-items-center"/>');
                var $info = $('<div class="d-flex align-items-center flex-grow-1" style="min-width:0;"/>')
                    .append($('<i class="bi-file-earmark-text fs-3 me-3 text-primary flex-shrink-0"/>'))
                    .append($('<div class="text-break" style="min-width:0;"/>')
                        .append($('<span class="d-block text-dark"/>').text(doc.originalFileName))
                        // Lead with the label the client gave the document (invoice, Bill of Entry, …);
                        // unlabelled documents simply omit it.
                        .append($('<small class="text-muted"/>').text(
                            [telegraphicDocumentTypeLabel(doc.documentType),
                                formatBytes(doc.sizeBytes),
                                doc.created ? formatDate(doc.created) : null]
                                .filter(Boolean).join(' · '))));
                // Soft action buttons (house style) — matches the back-office document actions
                var $actions = $('<div class="d-flex gap-2 mt-2 mt-sm-0 ms-sm-3 flex-shrink-0"/>')
                    .append($('<a class="btn btn-soft-info btn-sm" target="_blank"/>')
                        .attr('href', '/api/client/attachments/' + doc.id + '/download?preview=true')
                        .append($('<i class="bi-eye me-1"/>')).append(document.createTextNode('View')))
                    .append($('<a class="btn btn-soft-success btn-sm"/>')
                        .attr('href', '/api/client/attachments/' + doc.id + '/download')
                        .append($('<i class="bi-download me-1"/>')).append(document.createTextNode('Download')));
                $item.append($info).append($actions);
                $list.append($item);
            });
        },
        error: function () {
            toggleElementVisibility('telegraphicTransferDocumentsEmptyDiv', true);
        }
    });
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.modalEvents();
    setup.onFormSubmit();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeUtils();
    setup.initializeStickyBlock();
    loadTierContext();
    if (typeof isTelegraphic !== 'undefined' && isTelegraphic) {
        loadTtReview();
        loadTtDocuments();
    }
});
