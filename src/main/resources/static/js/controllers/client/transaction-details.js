let tranAuthorizationModal, verificationCodeSpan, approveTranForm, rejectTranForm, authSpinnerText;
let authInputText, actionIdHiddenInput, tokenReferenceHiddenInput, tranResponseMessageHeader, tranReferenceHeader;
let twoStepCodeInput1, authCodeInput, rejectionMessageInput;
let authHeader, deliveryChannelSpan;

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
            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
            toggleElementVisibility('authSpinnerDiv', true);
            manageElementClass(authSpinnerText, 'text-primary', true);
            manageElementClass(authSpinnerText, 'text-danger');
            authSpinnerText.text("Processing...");
            authHeader.text("Processing Request");   // failure path retitles — restore the default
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
                    authInputText.text(message);
                    manageElementClass(authInputText, 'text-danger', true);
                    toggleProperty('authorizeTranBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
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
});
