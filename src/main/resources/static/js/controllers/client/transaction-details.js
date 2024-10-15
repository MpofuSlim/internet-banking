let tranAuthorizationModal, verificationCodeSpan, approveTranForm, rejectTranForm, authSpinnerText;
let authInputText, actionIdHiddenInput, tokenReferenceHiddenInput, tranResponseMessageHeader, tranReferenceHeader;
let twoStepCodeInput1, authCodeInput, rejectionMessageInput;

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
    },
    initializeStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        })
    },
    onClickEvents: () => {
        $(document).on('click', '.cancelTranBtn', function () {
            helper.confirmationPrompt(events.cancelTransaction, 'Cancel Transaction');
        });

        $(document).on('click', '.resentTokenBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken();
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
            }
        );
        rejectTranForm.submit(function (ev) {
                if (ev.target.checkValidity()) {
                    ev.preventDefault();
                    events.rejectTransaction();
                }
            }
        );
    },
    modalEvents: () => {
        tranAuthorizationModal.on('hidden.bs.modal', function (e) {
            authInputText.text("");
            $('.code-input').val('');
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
                    helper.reloadPage();
                },
                error: function (response) {
                    displayToaster('Request failed', response.responseText, 'error');
                },
                complete: function (data) {
                    toggleElementVisibility('requestProcessingDiv');
                }
            });
        }
    },
    downloadTranConfirmation: () => {
        let url = `/api/client/transaction/${transactionId}`;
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
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('authorizeTranBtn', 'disabled');
                        twoStepCodeInput1.focus();
                    } else {
                        toggleElementVisibility('authSpinnerDiv');
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (response) {
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    authSpinnerText.text(response.responseText);
                }
            });
        }
    },
    resendAuthToken: () => {
        let URL = '/api/client/transaction/resendToken';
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
                        displayToaster('Request processed', response.responseDescription, 'success');
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (response) {
                    displayToaster('Request failed', response.responseText, 'error');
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
                        tranReferenceHeader.text(`Reference: ${response.upstreamReference}`);
                        tranResponseMessageHeader.text("Your transfer was successful!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranProofOfPaymentParagraph', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else if (isResponseCode(response, '01')) {
                        tranReferenceHeader.text(response.responseDescription);
                        tranResponseMessageHeader.text("Your transfer is partially approved")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranSuccessImageDiv', 'tranReferenceHeader'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else {
                        //if invalid token, stay on page and update error message
                        tranResponseMessageHeader.text(`Request failed: ${response.responseDescription}`)
                        toggleElementVisibility('tranResponseDisplayDiv', true);
                        toggleElementVisibility('tranProcessingDisplayDiv');
                    }

                    helper.reloadPage();
                },
                error: function (response) {
                    helper.resetAuthInputTextBox();
                    authInputText.text(response.responseText);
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
                        helper.reloadPage();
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
            requestId: transactionId,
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
    },
    reloadPage: (waitPeriod = 4000) => {
        setTimeout(function () {
            location.reload();
        }, waitPeriod);
    },
    confirmationPrompt: (callBackFunc, confirmationTitle,) => {

        if (!isNullOrUndefined(confirmationTitle)) {
            $('#confirmationTitle').text(confirmationTitle);
        }

        let confirmBtn = $('#confirmBtn');
        let confirmationDialog = $('#confirmationDialog');

        confirmBtn.off('click');
        confirmationDialog.modal("show");

        confirmBtn.click(function () {
            callBackFunc();
            confirmationDialog.modal('hide');
        });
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
