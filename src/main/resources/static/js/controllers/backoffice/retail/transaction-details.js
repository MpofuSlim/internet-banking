// This page serves ordinary back office transfers and the bank's own tax payments; the template says
// which endpoints to call. The fallback keeps the page working if the template never set it.
function apiBase() {
    return (typeof transactionApiBase !== 'undefined' && transactionApiBase)
        ? transactionApiBase : '/api/back-office/transactions';
}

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
                // No OTP panel on screen means the approver has 2FA off — the six code boxes are
                // still `required`, so validating here would refuse an authorization that needs no code.
                if (isElementVisible('authReferenceDisplayDiv') && isElementVisible('authInputDisplayDiv')) {
                    if (ev.target.checkValidity()) {
                        ev.preventDefault();
                        helper.resetAuthInputHelperText();
                        toggleElementVisibility('authProcessingDisplayDiv', true);
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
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
        let URL = `${apiBase()}/cancel`;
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
        let url = `${apiBase()}/${transactionId}/report`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    initiateTransaction: () => {
        let URL = `${apiBase()}/initiate/approval`;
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
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);

                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('authorizeTranBtn', 'disabled');

                        twoFactorAuthRequired = !!response.twoFactorAuthEnabled;

                        // An approver with 2FA switched off gets no code — asking for one
                        // strands them on a box that can never be filled.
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
        let URL = `${apiBase()}/resend-token`;

        if (useAlternateChannel) {
            URL = `${apiBase()}/resendToken/alternateChannel`;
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

                        // Channels have swapped — relabel both buttons so they still name where
                        // the next code actually goes.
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
        let URL = `${apiBase()}/approve`;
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
                        //if invalid token, stay on page and update error message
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
        let URL = `${apiBase()}/reject`;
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

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.modalEvents();
    setup.onFormSubmit();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeUtils();
    setup.initializeStickyBlock();
});
