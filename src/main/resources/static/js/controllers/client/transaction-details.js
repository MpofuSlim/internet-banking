let tranAuthorizationModal, verificationCodeSpan, approveTranForm, authSpinnerText;
let authInputText, actionIdHiddenInput, tokenReferenceHiddenInput, tranResponseMessageHeader, tranReferenceHeader;
let twoStepCodeInput1, authCodeInput;

const setup = {
    bindUI: () => {
        tranAuthorizationModal = $('#tranAuthorizationModal');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        authSpinnerText = $('#authSpinnerText');
        authInputText = $('#authInputText');
        approveTranForm = $('#approveTranForm');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
    },
    initializeStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        })
    },
    onClickEvents: () => {
        $(document).on('click', '.cancelTranBtn', function () {
            events.cancelTransaction();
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
    },
    initializeOtp: () => {
        const inputs = document.querySelectorAll("#otp-input input");
        for (let i = 0; i < inputs.length; i++) {
            const input = inputs[i];

            input.addEventListener("input", function () {
                // handling normal input
                if (input.value.length === 1 && i + 1 < inputs.length) {
                    inputs[i + 1].focus();
                }

                // if a value is pasted, put each character to each of the next input
                if (input.value.length > 1) {
                    // sanitise input
                    if (isNaN(input.value)) {
                        input.value = "";
                        updateInput();
                        return;
                    }

                    // split characters to array
                    const chars = input.value.split('');

                    for (let pos = 0; pos < chars.length; pos++) {
                        // if length exceeded the number of inputs, stop
                        if (pos + i >= inputs.length) break;

                        // paste value
                        let targetInput = inputs[pos + i];
                        targetInput.value = chars[pos];
                    }

                    // focus the input next to the last pasted character
                    let focus_index = Math.min(inputs.length - 1, i + chars.length);
                    inputs[focus_index].focus();
                }
                updateInput();
            });

            input.addEventListener("keydown", function (e) {
                // backspace button
                if (e.keyCode === 8 && input.value === '' && i !== 0) {
                    // shift next values towards the left
                    for (let pos = i; pos < inputs.length - 1; pos++) {
                        inputs[pos].value = inputs[pos + 1].value;
                    }

                    // clear previous box and focus on it
                    inputs[i - 1].value = '';
                    inputs[i - 1].focus();
                    updateInput();
                    return;
                }

                // delete button
                if (e.keyCode === 46 && i !== inputs.length - 1) {
                    // shift next values towards the left
                    for (let pos = i; pos < inputs.length - 1; pos++) {
                        inputs[pos].value = inputs[pos + 1].value;
                    }

                    // clear the last box
                    inputs[inputs.length - 1].value = '';
                    input.select();
                    e.preventDefault();
                    updateInput();
                    return;
                }

                // left button
                if (e.keyCode === 37) {
                    if (i > 0) {
                        e.preventDefault();
                        inputs[i - 1].focus();
                        inputs[i - 1].select();
                    }
                    return;
                }

                // right button
                if (e.keyCode === 39) {
                    if (i + 1 < inputs.length) {
                        e.preventDefault();
                        inputs[i + 1].focus();
                        inputs[i + 1].select();
                    }
                }
            });
        }

        function updateInput() {

            if (approveTranForm[0].checkValidity()) {
                helper.resetAuthInputHelperText();
            }

            document.querySelector("input[name=authCodeInput]").value = Array.from(inputs).reduce(
                function (otp, input) {
                    otp += (input.value.length) ? input.value : ' ';
                    return otp;
                }, "");
        }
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
        let URL = '/api/transaction/cancel';
        let httpMethod = 'POST';
        const successNote = 'Transaction was successfully cancelled';
        const cancelTranRequest = helper.getActionRequest();

        if (!isNullOrUndefined(cancelTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(cancelTranRequest),
                beforeSend: function (msg) {
                    toggleProperty('cancelTranBtn', 'disabled', true);
                },
                success: function () {
                    displayToaster('Request processed', successNote, 'success');
                    helper.reloadPage();
                },
                error: function (response) {
                    displayToaster('Request failed', response.responseText, 'error');
                },
                complete: function (data) {
                    toggleProperty('cancelTranBtn', 'disabled');
                }
            });
        }
    },
    downloadTranConfirmation: () => {
        let url = `/api/transaction/${transactionId}`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    initiateTransaction: () => {
        let URL = '/api/transaction/initiate/approval';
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
        let URL = '/api/transaction/resendToken';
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
        let URL = '/api/transaction/approve';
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
                    toggleElementVisibility('authProcessingDisplayDiv',);
                    toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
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
            token: authCodeInput.val(),
            status: 'APPROVED'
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
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.onFormSubmit();
    setup.initializeOtp();
    setup.onClickEvents();
    setup.initializeUtils();
    setup.initializeStickyBlock();
});
