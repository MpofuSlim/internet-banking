var beneficiaryId;

let authorizationModal, authForm, authorizeBtn;
let authHeader, authSpinnerDiv, authSpinnerText, authProcessingDisplayDiv;
let authReferenceDisplayDiv, authInputDisplayDiv, authInputTextDiv, authInputText;
let noAuthDisplayDiv, noAuthMessage;
let actionIdHiddenInput, tokenReferenceHiddenInput, authCodeInput;
let rejectBeneficiaryForm, rejectionMessageInput;
let twoStepCodeInput1, deliveryChannelSpan, verificationCodeSpan;
let processingDisplayDiv, responseDisplayDiv, successImageDiv, errorImageDiv, responseMessageHeader, authFooter;

const setup = {
    bindUI: () => {
        authorizationModal = $('#authorizationModal');
        authForm = $('#authForm');
        authorizeBtn = $('#authorizeBtn');
        authHeader = $('#authHeader');
        authSpinnerDiv = $('#authSpinnerDiv');
        authSpinnerText = $('#authSpinnerText');
        authProcessingDisplayDiv = $('#authProcessingDisplayDiv');
        authReferenceDisplayDiv = $('#authReferenceDisplayDiv');
        authInputDisplayDiv = $('#authInputDisplayDiv');
        authInputTextDiv = $('#authInputTextDiv');
        authInputText = $('#authInputText');
        noAuthDisplayDiv = $('#noAuthDisplayDiv');
        noAuthMessage = $('#noAuthMessage');
        rejectBeneficiaryForm = $('#rejectBeneficiaryForm');
        rejectionMessageInput = $('#rejectionMessageInput');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        authCodeInput = $('#authCodeInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        processingDisplayDiv = $('#processingDisplayDiv');
        responseDisplayDiv = $('#responseDisplayDiv');
        successImageDiv = $('#successImageDiv');
        errorImageDiv = $('#errorImageDiv');
        responseMessageHeader = $('#responseMessageHeader');
        authFooter = $('#authFooter');
    },

    onClickEvents: () => {
        // Initiate approval
        $('#initiateApprovalBtn').on('click', function () {
            noAuthMessage.text('Almost there! Tap Authorize to approve this beneficiary');
            authorizeBtn.html('<i class="bi-cursor-fill me-1"></i>Authorize');
            events.initiateApproval();
            authorizationModal.modal('show');
        });

        // Resend token
        $(document).on('click', '.resentTokenBtn', function () {
            authSpinnerText.text('Processing...');
            $('.code-input').val('');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken(false);
        });

        // Resend token alternate channel
        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            authSpinnerText.text('Processing...');
            $('.code-input').val('');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken(true);
        });

        // Cancel beneficiary
        $('#cancelBeneficiaryBtn').on('click', function () {
            confirmationPrompt(events.cancelBeneficiary, 'Cancel Beneficiary');
        });

        // Delete beneficiary
        $('#deleteBeneficiaryBtn').on('click', function () {
            confirmationPrompt(events.deleteBeneficiary, 'Delete Beneficiary');
        });
    },

    onFormSubmit: () => {
        authForm.submit(function (ev) {
            if (isElementVisible('authReferenceDisplayDiv') && isElementVisible('authInputDisplayDiv')) {
                if (ev.target.checkValidity()) {
                    ev.preventDefault();
                    helper.resetAuthInputHelperText();
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    events.approveBeneficiary();
                } else {
                    authInputText.text('Enter complete verification code');
                    toggleElementVisibility('authInputTextDiv', true);
                }
            } else {
                ev.preventDefault();
                toggleElementsVisibility(['noAuthDisplayDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                events.approveBeneficiary();
            }
        });

        rejectBeneficiaryForm.submit(function (ev) {
            ev.preventDefault();
            if (ev.target.checkValidity()) {
                events.rejectBeneficiary();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },

    modalEvents: () => {
        authorizationModal.on('hidden.bs.modal', function () {
            authInputText.text('');
            $('.code-input').val('');
            authCodeInput.val('');
            toggleElementVisibility('authInputTextDiv');
            toggleProperty('authorizeBtn', 'disabled', 'disabled', true);
            toggleElementVisibility('authProcessingDisplayDiv', true);
            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
            toggleElementVisibility('authSpinnerDiv', true);
            manageElementClass(authSpinnerText, 'text-primary', true);
            manageElementClass(authSpinnerText, 'text-danger');
            authSpinnerText.text('Processing...');
            toggleElementVisibility('responseDisplayDiv');
            toggleElementVisibility('processingDisplayDiv', true);
            toggleElementVisibility('successImageDiv');
            toggleElementVisibility('errorImageDiv', true);
            toggleElementVisibility('authFooter', true);
        });
    },

    initializeUtils: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });
    }
};

const events = {
    initiateApproval: () => {
        $.ajax({
            url: '/api/client/beneficiary/' + beneficiaryId + '/initiate-approval',
            type: 'POST',
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    verificationCodeSpan.text(response.reference);
                    actionIdHiddenInput.val(response.actionId);
                    tokenReferenceHiddenInput.val(response.reference);
                    deliveryChannelSpan.text(response.deliveryChannel);

                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleProperty('authorizeBtn', 'disabled');

                    if (response.twoFactorAuthEnabled) {
                        authHeader.text('2-Step Beneficiary Authorization');
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        $('.resentTokenBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        $('.resentTokenAlternateChannelBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        twoStepCodeInput1.focus();
                    } else {
                        authHeader.text('Beneficiary Authorization');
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
    },

    approveBeneficiary: () => {
        var payload = helper.getApprovalRequest();
        toggleProperty('authorizeBtn', 'disabled', 'disabled', true);

        $.ajax({
            url: '/api/client/beneficiary/approve',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(payload),
            success: function (response) {
                toggleElementVisibility('authorizeBtn');

                if (response.status === 'ACTIVE') {
                    helper.showSuccess('Beneficiary has been approved and is now active');
                    reloadPage();
                } else if (response.status === 'PARTIALLY_APPROVED') {
                    helper.showSuccess(response.responseDescription || 'Beneficiary partially approved');
                    reloadPage();
                } else {
                    helper.showError(response.responseDescription || 'Failed to approve beneficiary');
                    toggleProperty('authorizeBtn', 'disabled');
                }
            },
            error: function (xhr) {
                helper.resetAuthInputTextBox();
                const message = getSafeErrorMessage(xhr, 'Beneficiary approval failed.');
                authInputText.text(message);
                manageElementClass(authInputText, 'text-danger', true);
                toggleProperty('authorizeBtn', 'disabled');
                toggleElementVisibility('authProcessingDisplayDiv');
                toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
            }
        });
    },

    rejectBeneficiary: () => {
        var payload = helper.getRejectionRequest();

        $.ajax({
            url: '/api/client/beneficiary/reject',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(payload),
            beforeSend: function () {
                $('#rejectBeneficiaryModal').modal('hide');
                toggleElementVisibility('requestProcessingDiv', true);
                toggleElementVisibility('approvalDiv');
            },
            success: function (response) {
                if (response.status === 'REJECTED') {
                    displayToaster('Request processed', 'Beneficiary has been rejected', 'success');
                    reloadPage();
                } else {
                    displayToaster('Request failed', response.responseDescription || 'Failed to reject beneficiary', 'error');
                }
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Beneficiary rejection failed.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                toggleElementVisibility('requestProcessingDiv');
            }
        });
    },

    resendAuthToken: (useAlternateChannel) => {
        var url = useAlternateChannel
            ? '/api/client/beneficiary/resendToken/alternateChannel'
            : '/api/client/beneficiary/resendToken';

        var resendRequest = helper.getResendAuthTokenRequest();

        $.ajax({
            type: 'POST',
            url: url,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(resendRequest),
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
                        $('.resentTokenBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        $('.resentTokenAlternateChannelBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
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
    },

    cancelBeneficiary: () => {
        $.ajax({
            url: '/api/client/beneficiary/' + beneficiaryId + '/cancel',
            type: 'POST',
            beforeSend: function () {
                toggleElementVisibility('requestProcessingDiv', true);
                toggleElementVisibility('approvalDiv');
            },
            success: function () {
                displayToaster('Request processed', 'Beneficiary has been cancelled', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to cancel beneficiary');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                toggleElementVisibility('requestProcessingDiv');
            }
        });
    },

    deleteBeneficiary: () => {
        $.ajax({
            url: '/api/client/beneficiary/' + beneficiaryId,
            type: 'DELETE',
            beforeSend: function () {
                toggleElementVisibility('requestProcessingDiv', true);
                toggleElementVisibility('approvalDiv');
            },
            success: function () {
                displayToaster('Request processed', 'Beneficiary has been deleted', 'success');
                setTimeout(function () {
                    window.location.href = '/beneficiaries';
                }, 2000);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to delete beneficiary');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                toggleElementVisibility('requestProcessingDiv');
            }
        });
    }
};

const helper = {
    getApprovalRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val()
        };
    },

    getRejectionRequest: () => {
        return {
            requestId: beneficiaryId,
            message: rejectionMessageInput.val()
        };
    },

    getResendAuthTokenRequest: () => {
        return {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        };
    },

    resetAuthInputHelperText: () => {
        authInputText.text('');
        authSpinnerText.text('');
        toggleElementsVisibility(['authInputTextDiv', 'authSpinnerText']);
    },

    resetAuthInputTextBox: () => {
        $('.code-input').val('');
    },

    showSuccess: (message) => {
        toggleElementVisibility('processingDisplayDiv');
        toggleElementVisibility('responseDisplayDiv', true);
        toggleElementVisibility('successImageDiv', true);
        toggleElementVisibility('errorImageDiv');
        responseMessageHeader.text(message);
        toggleElementVisibility('authFooter');
    },

    showError: (message) => {
        toggleElementVisibility('authSpinnerDiv');
        manageElementClass(authSpinnerText, 'text-primary');
        manageElementClass(authSpinnerText, 'text-danger', true);
        authSpinnerText.text(message);
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.modalEvents();
    setup.onFormSubmit();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeUtils();
});
