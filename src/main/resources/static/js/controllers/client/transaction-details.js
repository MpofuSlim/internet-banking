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
                        toggleElementVisibility('authSpinnerDiv', true);
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    toggleElementVisibility('authSpinnerDiv', true);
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
                    }
                },
                error: function () {
                    displayToaster('Request failed', 'Error processing request', 'error');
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
            if (!ctx || !ctx.tiers || !ctx.tiers.length) return;
            renderTierStepper(ctx);
            toggleElementVisibility('tierStepperWrapper', true);
        }
    });
}

function renderTierStepper(ctx) {

    var $stepper = $('#tierStepper').empty();
    if (ctx.parallel) {
        $stepper.append($('<div class="alert alert-soft-info small py-2 mb-3"/>').html(
                '<i class="bi-arrow-left-right me-1"></i> ' +
                'This client uses <strong>parallel approval</strong> — all tiers can approve concurrently.'));
    }

    var $ul = $('<ul class="js-step-progress step-progress-static step step-sm step-icon-sm step-inline step-item-between mb-3"/>');
    ctx.tiers.forEach(function (slot) {
        var done = slot.approvedCount >= slot.requiredApprovals;
        var current = !done && (ctx.parallel || ctx.currentTier === slot.tierLevel);
        var stateClass = done ? 'is-valid' : current ? 'is-active' : '';
        var iconClass = done ? 'step-icon-success'
                : current ? 'step-icon-primary' : 'step-icon-soft-dark';
        var iconBody = done ? '<i class="bi-check-lg"></i>' : slot.tierLevel;

        var $li = $('<li class="step-item"/>').addClass(stateClass);
        var $wrap = $('<div class="step-content-wrapper"/>');
        $wrap.append($('<span class="step-icon"/>').addClass(iconClass).html(iconBody));

        var $content = $('<div class="step-content"/>');
        $content.append($('<span class="step-title d-block"/>').text(
                'Tier ' + slot.tierLevel + ' — ' + (slot.name || '')));
        $content.append($('<span class="step-text small text-muted d-block"/>').text(
                slot.approvedCount + ' of ' + slot.requiredApprovals + ' approved'));

        if (slot.memberNames && slot.memberNames.length) {
            var $stack = $('<div class="avatar-group avatar-group-xs avatar-circle mt-2"/>');
            slot.memberNames.slice(0, 4).forEach(function (n) {
                $stack.append($('<span class="avatar avatar-soft-info avatar-circle"/>')
                        .attr('title', n)
                        .append($('<span class="avatar-initials"/>').text(initials(n))));
            });
            if (slot.memberNames.length > 4) {
                $stack.append($('<span class="avatar avatar-soft-secondary avatar-circle"/>')
                        .append($('<span class="avatar-initials"/>').text('+' + (slot.memberNames.length - 4))));
            }
            $content.append($stack);
        }

        $wrap.append($content);
        $li.append($wrap);
        $ul.append($li);
    });
    $stepper.append($ul);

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
        var $row = $('<div class="d-flex align-items-start py-2 border-bottom"/>');
        $row.append($('<div class="me-2 pt-1"/>').html('<i class="bi ' + statusIcon + '"></i>'));
        var $body = $('<div class="flex-grow-1 small"/>');
        $body.append($('<div/>').html(
                '<span class="fw-semibold">Tier ' + e.tierLevel + '</span> ' +
                '<span class="text-muted">' + statusLabel + ' by</span> ' +
                $('<span/>').text(e.actorName || '?').prop('outerHTML')));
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
