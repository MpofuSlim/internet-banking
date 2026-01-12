let authorizationModal, rejectRequestModal, confirmationDialog;
let approveRequestForm, rejectRequestForm;
let initiateAuthorizationBtn, cancelBtn, rejectSubmitBtn, authorizeBtn, confirmBtn;
let rejectionMessageInput;
let actionIdHiddenInput, tokenReferenceHiddenInput, authCodeInput;
let authSpinnerDiv, authSpinnerText, authReferenceDisplayDiv, authInputDisplayDiv, authProcessingDisplayDiv;
let noAuthDisplayDiv, authInputTextDiv, authInputText, responseDisplayDiv, processingDisplayDiv;
let successImageDiv, errorImageDiv, responseMessageHeader, authFooter, deliveryChannelSpan, verificationCodeSpan;

const setup = {
    bindUI: () => {
        authorizationModal = $('#authorizationModal');
        rejectRequestModal = $('#rejectRequestModal');
        confirmationDialog = $('#confirmationDialog');
        approveRequestForm = $('#approveRequestForm');
        rejectRequestForm = $('#rejectRequestForm');
        initiateAuthorizationBtn = $('#initiateAuthorizationBtn');
        cancelBtn = $('#cancelBtn');
        rejectSubmitBtn = $('#rejectSubmitBtn');
        authorizeBtn = $('#authorizeBtn');
        confirmBtn = $('#confirmBtn');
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
        deliveryChannelSpan = $('#deliveryChannelSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
    },
    bindEvents: () => {
        initiateAuthorizationBtn.click(function () {
            events.initiateApproval();
        });

        cancelBtn.click(function () {
            confirmationDialog.modal('show');
        });

        confirmBtn.click(function () {
            events.cancelRequest();
        });

        rejectRequestForm.submit(function (event) {
            event.preventDefault();
            if (event.target.checkValidity()) {
                events.rejectRequest();
            }
        });

        approveRequestForm.submit(function (event) {
            event.preventDefault();
            events.approveRequest();
        });

        $('.resendTokenBtn').click(function () {
            events.resendToken(false);
        });

        $('.resendTokenAlternateChannelBtn').click(function () {
            events.resendToken(true);
        });

        $('.downloadConfirmationBtn').click(function () {
            events.downloadConfirmation();
        });

        // OTP input handling
        $('.code-input').on('input', function () {
            if (this.value.length >= 1) {
                $(this).next().find('.code-input').focus();
            }
            helper.updateAuthCode();
        });

        $('.code-input').on('keydown', function (e) {
            if (e.key === 'Backspace' && this.value.length === 0) {
                $(this).parent().prev().find('.code-input').focus();
            }
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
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
        authorizationModal.modal('show');
        helper.resetAuthModal();
        authSpinnerText.text('Initiating approval...');

        $.ajax({
            url: '/api/client/service-request/initiate/approval',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: requestId}),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    actionIdHiddenInput.val(response.actionId);
                    tokenReferenceHiddenInput.val(response.reference);

                    authProcessingDisplayDiv.addClass('d-none');
                    authorizeBtn.prop('disabled', false);

                    if (response.twoFactorAuthEnabled) {
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel || 'email');
                        authReferenceDisplayDiv.removeClass('d-none');
                        authInputDisplayDiv.removeClass('d-none');
                    } else {
                        noAuthDisplayDiv.removeClass('d-none');
                    }
                } else {
                    helper.showError(response.responseDescription || 'Failed to initiate approval');
                }
            },
            error: function (xhr) {
                helper.showError(xhr.responseJSON?.message || 'Failed to initiate approval');
            }
        });
    },

    approveRequest: () => {
        const authCode = authCodeInput.val();
        authorizeBtn.prop('disabled', true);
        authSpinnerDiv.removeClass('d-none');
        authSpinnerText.text('Processing approval...');
        authInputDisplayDiv.addClass('d-none');
        authReferenceDisplayDiv.addClass('d-none');
        noAuthDisplayDiv.addClass('d-none');

        $.ajax({
            url: '/api/client/service-request/approve',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                resourceId: requestId,
                actionId: actionIdHiddenInput.val(),
                token: authCode,
                reference: tokenReferenceHiddenInput.val()
            }),
            success: function (response) {
                if (response.responseCode === '00') {
                    helper.showSuccess('Service request has been approved successfully');
                    setTimeout(function () {
                        window.location.reload();
                    }, 2000);
                } else if (response.responseCode === '01') {
                    helper.showSuccess(response.responseDescription || 'Request partially approved');
                    setTimeout(function () {
                        window.location.reload();
                    }, 2000);
                } else {
                    helper.showError(response.responseDescription || 'Failed to approve request');
                    authorizeBtn.prop('disabled', false);
                }
            },
            error: function (xhr) {
                helper.showError(xhr.responseJSON?.message || 'Failed to approve request');
                authorizeBtn.prop('disabled', false);
            }
        });
    },

    rejectRequest: () => {
        rejectSubmitBtn.prop('disabled', true);

        $.ajax({
            url: '/api/client/service-request/reject',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                requestId: requestId,
                message: rejectionMessageInput.val()
            }),
            success: function (response) {
                rejectRequestModal.modal('hide');
                if (response.responseCode === '02' || response.status === 'REJECTED') {
                    displayToaster('Request Rejected', 'Service request has been rejected', 'success');
                    setTimeout(function () {
                        window.location.reload();
                    }, 1500);
                } else {
                    displayToaster('Error', response.responseDescription || 'Failed to reject request', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Error', xhr.responseJSON?.message || 'Failed to reject request', 'error');
            },
            complete: function () {
                rejectSubmitBtn.prop('disabled', false);
            }
        });
    },

    cancelRequest: () => {
        confirmBtn.prop('disabled', true);

        $.ajax({
            url: '/api/client/service-request/cancel',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: requestId}),
            success: function (response) {
                confirmationDialog.modal('hide');
                if (response.status === 'CANCELLED') {
                    displayToaster('Request Cancelled', 'Service request has been cancelled', 'success');
                    setTimeout(function () {
                        window.location.reload();
                    }, 1500);
                } else {
                    displayToaster('Error', response.responseDescription || 'Failed to cancel request', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Error', xhr.responseJSON?.message || 'Failed to cancel request', 'error');
            },
            complete: function () {
                confirmBtn.prop('disabled', false);
            }
        });
    },

    resendToken: (useAlternateChannel) => {
        const url = useAlternateChannel
            ? '/api/client/service-request/resendToken/alternateChannel'
            : '/api/client/service-request/resendToken';

        $.ajax({
            url: url,
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: actionIdHiddenInput.val(),
                tokenReference: tokenReferenceHiddenInput.val()
            }),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    tokenReferenceHiddenInput.val(response.tokenReference);
                    verificationCodeSpan.text(response.tokenReference);
                    deliveryChannelSpan.text(response.deliveryChannel || 'email');
                    displayToaster('Code Sent', 'A new verification code has been sent', 'success');
                } else {
                    displayToaster('Error', response.responseDescription || 'Failed to resend code', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Error', xhr.responseJSON?.message || 'Failed to resend code', 'error');
            }
        });
    }
};

const helper = {
    resetAuthModal: () => {
        authSpinnerDiv.removeClass('d-none');
        authSpinnerText.text('');
        authReferenceDisplayDiv.addClass('d-none');
        authInputDisplayDiv.addClass('d-none');
        noAuthDisplayDiv.addClass('d-none');
        authInputTextDiv.addClass('d-none');
        responseDisplayDiv.addClass('d-none');
        processingDisplayDiv.removeClass('d-none');
        successImageDiv.addClass('d-none');
        errorImageDiv.removeClass('d-none');
        authFooter.removeClass('d-none');
        authorizeBtn.prop('disabled', true);
        $('.code-input').val('');
        authCodeInput.val('');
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
    },

    showSuccess: (message) => {
        processingDisplayDiv.addClass('d-none');
        responseDisplayDiv.removeClass('d-none');
        successImageDiv.removeClass('d-none');
        errorImageDiv.addClass('d-none');
        responseMessageHeader.text(message);
        authFooter.addClass('d-none');
    },

    showError: (message) => {
        authSpinnerDiv.addClass('d-none');
        authSpinnerText.removeClass('text-primary').addClass('text-danger');
        authSpinnerText.text(message);
        authSpinnerText.removeClass('d-none');
    }
};

$(document).ready(function () {
    setup.bindUI();
    setup.bindEvents();
    setup.initializeComponents();
    initializeCsrf();
});
