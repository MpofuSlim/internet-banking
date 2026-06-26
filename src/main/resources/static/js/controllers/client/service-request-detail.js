let authorizationModal, rejectRequestModal;
let approveRequestForm, rejectRequestForm;
let initiateAuthorizationBtn, rejectSubmitBtn, authorizeBtn;
let rejectionMessageInput;
let actionIdHiddenInput, tokenReferenceHiddenInput, authCodeInput;
let authSpinnerDiv, authSpinnerText, authReferenceDisplayDiv, authInputDisplayDiv, authProcessingDisplayDiv;
let noAuthDisplayDiv, authInputTextDiv, authInputText, responseDisplayDiv, processingDisplayDiv;
let successImageDiv, errorImageDiv, responseMessageHeader, authFooter, authHeader, deliveryChannelSpan, verificationCodeSpan;
let twoStepCodeInput1;

const setup = {
    bindUI: () => {
        authorizationModal = $('#authorizationModal');
        rejectRequestModal = $('#rejectRequestModal');
        approveRequestForm = $('#approveRequestForm');
        rejectRequestForm = $('#rejectRequestForm');
        initiateAuthorizationBtn = $('#initiateAuthorizationBtn');
        rejectSubmitBtn = $('#rejectSubmitBtn');
        authorizeBtn = $('#authorizeBtn');
        rejectionMessageInput = $('#rejectionMessageInput');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        authCodeInput = $('#authCodeInput');
        authSpinnerDiv = $('#authSpinnerDiv');
        authSpinnerText = $('#authSpinnerText');
        authReferenceDisplayDiv = $('#authReferenceDisplayDiv');
        authInputDisplayDiv = $('#authInputDisplayDiv');
        authProcessingDisplayDiv = $('#authProcessingDisplayDiv');
        noAuthDisplayDiv = $('#noAuthDisplayDiv');
        authInputTextDiv = $('#authInputTextDiv');
        authInputText = $('#authInputText');
        responseDisplayDiv = $('#responseDisplayDiv');
        processingDisplayDiv = $('#processingDisplayDiv');
        successImageDiv = $('#successImageDiv');
        errorImageDiv = $('#errorImageDiv');
        responseMessageHeader = $('#responseMessageHeader');
        authFooter = $('#authFooter');
        authHeader = $('#authHeader');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
    },
    initializeStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        })
    },
    onClickEvents: () => {
        $(document).on('click', '#cancelBtn', function () {
            confirmationPrompt(events.cancelRequest, 'Cancel Request', 'Are you sure you want to cancel this service request?');
        });

        $(document).on('click', '.resendTokenBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            approveRequestForm.removeClass('was-validated');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendToken(false);
        });

        $(document).on('click', '.resendTokenAlternateChannelBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            approveRequestForm.removeClass('was-validated');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendToken(true);
        });

        $(document).on('click', '.downloadConfirmationBtn', function () {
            events.downloadConfirmation();
        });

        $(document).on('click', '#initiateAuthorizationBtn', function () {
            events.initiateApproval();
            authorizationModal.modal('show');
        });
    },
    onFormSubmit: () => {
        approveRequestForm.submit(function (event) {
            if (isElementVisible('authReferenceDisplayDiv') && isElementVisible('authInputDisplayDiv')) {
                if (event.target.checkValidity()) {
                    event.preventDefault();
                    helper.resetAuthInputHelperText();
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    events.approveRequest();
                } else {
                    authInputText.text("Enter complete verification code");
                    toggleElementVisibility('authInputTextDiv', true);
                }
            } else {
                toggleElementsVisibility(['noAuthDisplayDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                events.approveRequest();
            }
        });

        rejectRequestForm.submit(function (event) {
            event.preventDefault();
            if (event.target.checkValidity()) {
                events.rejectRequest();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        authorizationModal.on('hidden.bs.modal', function () {
            authInputText.text("");
            $('.code-input').val('');
            approveRequestForm.removeClass('was-validated');
            toggleElementVisibility('authInputTextDiv');
            toggleProperty('authorizeBtn', 'disabled', 'disabled', true);
            toggleElementVisibility('authProcessingDisplayDiv', true);
            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
            toggleElementVisibility('authSpinnerDiv', true);
            manageElementClass(authSpinnerText, 'text-primary', true);
            manageElementClass(authSpinnerText, 'text-danger');
            authSpinnerText.text("Processing...");
        })
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });
    }
};

const events = {
    downloadConfirmation: () => {
        const url = `/api/client/service-request/${requestId}/report`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            displayToaster('Error', 'Please allow popups for this website', 'error');
        }
    },

    initiateApproval: () => {
        const requestData = {requestId: requestId};

        if (!isNullOrUndefined(requestData)) {
            $.ajax({
                url: '/api/client/service-request/initiate/approval',
                type: 'POST',
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify(requestData),
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);

                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('authorizeBtn', 'disabled');

                        if (response.twoFactorAuthEnabled) {
                            authHeader.text("2-Step Request Authorization");
                            verificationCodeSpan.text(response.reference);
                            deliveryChannelSpan.text(response.deliveryChannel);
                            $('.resendTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resendTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                            twoStepCodeInput1.focus();
                        } else {
                            authHeader.text("Request Authorization");
                            toggleElementsVisibility(['noAuthDisplayDiv'], true);
                        }
                    } else {
                        toggleElementVisibility('authSpinnerDiv');
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (xhr) {
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    const message = getSafeErrorMessage(xhr, 'Failed to initiate approval.');
                    authSpinnerText.text(message);
                }
            });
        }
    },

    approveRequest: () => {
        const approveData = {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val()
        };

        if (!isNullOrUndefined(approveData)) {
            $.ajax({
                url: '/api/client/service-request/approve',
                type: 'POST',
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify(approveData),
                beforeSend: function () {
                    toggleProperty('authorizeBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        toggleElementVisibility('authorizeBtn');
                        responseMessageHeader.text("Request approved and submitted for processing");
                        toggleElementsVisibility(['responseDisplayDiv', 'successImageDiv'], true);
                        toggleElementsVisibility(['processingDisplayDiv', 'errorImageDiv']);
                        reloadPage();
                    } else if (isResponseCode(response, '01')) {
                        toggleElementVisibility('authorizeBtn');
                        responseMessageHeader.text(response.responseDescription || 'Request partially approved');
                        toggleElementsVisibility(['responseDisplayDiv', 'successImageDiv'], true);
                        toggleElementsVisibility(['processingDisplayDiv', 'errorImageDiv']);
                        reloadPage();
                    } else {
                        // Business failure (e.g. invalid token): keep the user on the verification
                        // screen with an inline error so they can re-enter the code. No reloadPage()
                        // here — reloading would discard the message. Mirrors the network-error path below.
                        helper.resetAuthInputTextBox();
                        authInputText.text(`Request failed: ${response.responseDescription}`);
                        manageElementClass(authInputText, 'text-danger', true);
                        toggleProperty('authorizeBtn', 'disabled');
                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
                    }
                },
                error: function (xhr) {
                    helper.resetAuthInputTextBox();
                    const message = getSafeErrorMessage(xhr, 'Request approval failed.');
                    authInputText.text(message);
                    manageElementClass(authInputText, 'text-danger', true);
                    toggleProperty('authorizeBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
                }
            });
        }
    },

    rejectRequest: () => {
        // For a batched child this is a per-instruction (resource-entry) rejection: the parent batch is
        // the resource and THIS instruction is the entry. A standalone request rejects itself.
        const isBatchEntry = !isNullOrUndefined(batchId) && batchId !== 'null' && batchId !== '';
        const rejectData = {
            requestId: isBatchEntry ? batchId : requestId,
            requestEntryId: isBatchEntry ? requestId : null,
            message: rejectionMessageInput.val()
        };

        if (!isNullOrUndefined(rejectData)) {
            $.ajax({
                url: '/api/client/service-request/reject',
                type: 'POST',
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify(rejectData),
                beforeSend: function () {
                    rejectSubmitBtn.prop('disabled', true);
                    $('#rejectRequestModal').modal('hide');
                    toggleElementVisibility('requestProcessingDiv', true);
                    toggleElementVisibility('requestOptionsDiv');
                },
                success: function (response) {
                    if (isResponseCode(response, '02')) {
                        displayToaster('Request processed', response.responseDescription, 'success');
                        reloadPage();
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                        // Restore the action buttons hidden in beforeSend so the user can retry.
                        rejectSubmitBtn.prop('disabled', false);
                        toggleElementVisibility('requestOptionsDiv', true);
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to reject request.');
                    displayToaster('Request failed', message, 'error');
                    // Restore the action buttons hidden in beforeSend so the user can retry.
                    rejectSubmitBtn.prop('disabled', false);
                    toggleElementVisibility('requestOptionsDiv', true);
                },
                complete: function () {
                    toggleElementVisibility('requestProcessingDiv');
                }
            });
        }
    },

    cancelRequest: () => {
        const cancelData = {requestId: requestId};

        if (!isNullOrUndefined(cancelData)) {
            $.ajax({
                url: '/api/client/service-request/cancel',
                type: 'POST',
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify(cancelData),
                beforeSend: function () {
                    toggleElementVisibility('requestProcessingDiv', true);
                    toggleElementVisibility('requestOptionsDiv');
                },
                success: function () {
                    displayToaster('Request processed', 'Service request was successfully cancelled', 'success');
                    reloadPage();
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to cancel request.');
                    displayToaster('Request failed', message, 'error');
                    // Restore the action buttons hidden in beforeSend so the user can retry.
                    toggleElementVisibility('requestOptionsDiv', true);
                },
                complete: function () {
                    toggleElementVisibility('requestProcessingDiv');
                }
            });
        }
    },

    resendToken: (useAlternateChannel) => {
        let url = '/api/client/service-request/resendToken';
        if (useAlternateChannel) {
            url = '/api/client/service-request/resendToken/alternateChannel';
        }

        const resendData = {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        };

        if (!isNullOrUndefined(resendData)) {
            $.ajax({
                url: url,
                type: 'POST',
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify(resendData),
                beforeSend: function () {
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                    toggleProperty('authorizeBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        displayToaster('Request processed', response.responseDescription, 'success');

                        if (useAlternateChannel) {
                            $('.resendTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resendTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                        }
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to resend code.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function () {
                    toggleProperty('authorizeBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                    twoStepCodeInput1.focus();
                }
            });
        }
    }
};

const helper = {
    resetAuthInputHelperText: () => {
        authInputText.text("");
        authSpinnerText.text("");
        toggleElementsVisibility(['authInputTextDiv', 'authSpinnerText']);
    },
    resetAuthInputTextBox: () => {
        $('.code-input').val('');
    },
    updateAuthCode: () => {
        let code = '';
        $('.code-input').each(function () {
            code += $(this).val();
        });
        authCodeInput.val(code);

        if (code.length === 6) {
            authorizeBtn.prop('disabled', false);
        }
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.modalEvents();
    setup.onFormSubmit();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeComponents();
    setup.initializeStickyBlock();
});
