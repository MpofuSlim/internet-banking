let transferForm, sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput, viewTransactionBtn;
let tranConfirmationSwitch, destinationBankInput, beneficiaryNameInput, destinationBranchInput;
let sourceAccountSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan, verificationCodeSpan;
let destinationBankSpan, destinationBranchSpan, beneficiarySpan;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput, beneficiaryNameHiddenInput;
let twoStepCodeInput1, authCodeInput;
let authSpinnerText, tranResponseMessageHeader, tranReferenceHeader, tranAlertHeader, tranAlertText;

const setup = {
    bindUI: () => {
        transferForm = $('#transferForm');
        sourceAccountInput = $('#tranSourceAccount');
        destinationAccountInput = $('#tranDestinationAccount');
        destinationBankInput = $('#transferDestinationBank');
        destinationBranchInput = $('#transferDestinationBranch');
        beneficiaryNameInput = $('#transferBeneficiaryName');
        tranAmountInput = $('#tranAmount');
        tranNarrationInput = $('#tranNarration');
        tranConfirmationSwitch = $('#tranConfirmationSwitch');
        viewTransactionBtn = $('#viewTransactionBtn');
        sourceAccountSpan = $('#sourceAccountSpan');
        destinationAccountSpan = $('#destinationAccountSpan');
        narrationSpan = $('#narrationSpan');
        currencySpan = $('#currencySpan');
        amountSpan = $('#amountSpan');
        destinationBankSpan = $('#destinationBankSpan');
        destinationBranchSpan = $('#destinationBranchSpan');
        beneficiarySpan = $('#beneficiarySpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tranIdHiddenInput = $('#tranIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        beneficiaryNameHiddenInput = $('#beneficiaryNameHiddenInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
        authSpinnerText = $('#authSpinnerText');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
        tranAlertText = $('#tranAlertText');
        tranAlertHeader = $('#tranAlertHeader');
    },
    initializeStepForm: () => {
        HSBsDropdown.init();
        new HSStepForm('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("transferStepFormProgress").style.display = 'none'
                document.getElementById("transferStepFormContent").style.display = 'none'
                document.getElementById("transferStepSuccessMessage").style.display = 'block'
                events.approveTransaction();
            },
            onNextStep: function () {
                //check if tran is ready to initiate
                if (helper.isTransactionReady()) {
                    events.initiateTransaction();
                } else {
                    helper.populateSummary();
                }

                helper.scrollToTop();
            },
            onPrevStep: function () {
                tranConfirmationSwitch.prop('checked', false);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementVisibility('tranAlertDiv');
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("Processing...");
                helper.scrollToTop();
            }
        });
    },
    onClickEvents: () => {
        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken();
        });

        $(document).on('click', '.tranDeferAuthBtn', function () {
            window.location.href = `/transactions/${tranIdHiddenInput.val()}`;
        });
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

            document.querySelector("input[name=authCodeInput]").value = Array.from(inputs).reduce(
                function (otp, input) {
                    otp += (input.value.length) ? input.value : ' ';
                    return otp;
                }, "");
        }
    },
}

const events = {
    initiateTransaction: () => {
        let URL = '/api/transaction/initiate';
        let httpMethod = 'POST';
        const tranRequest = helper.getTransactionRequest();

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
                        tranIdHiddenInput.val(response.resourceId);
                        tokenReferenceHiddenInput.val(response.reference);
                        viewTransactionBtn.attr('href', `/transactions/${response.resourceId}`);
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        twoStepCodeInput1.focus();
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (response) {
                    //find a way to move back or show error to user
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    authSpinnerText.text(response.responseText);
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
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        tranReferenceHeader.text(`Reference: ${response.upstreamReference}`);
                        tranResponseMessageHeader.text("Your transfer was successful!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranProofOfPaymentParagraph', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else {
                        tranResponseMessageHeader.text(`Request failed: ${response.responseDescription}`)
                        toggleElementVisibility('tranResponseDisplayDiv', true);
                        toggleElementVisibility('tranProcessingDisplayDiv');
                    }
                },
                error: function (response) {
                    toggleElementsVisibility(['tranResponseDisplayDiv'], true);
                    toggleElementVisibility('tranProcessingDisplayDiv');
                    tranResponseMessageHeader.text(`Request failed: ${response.responseText}`);
                }
            });
        }
    },
    getAccountName: (accountNumber) => {
        let accountName = "";
        if (!isNullOrUndefined(accountNumber)) {
            $.ajax({
                type: "GET",
                url: `/api/back-office/client/123456789/account/${accountNumber}/details`,
                success: function (response) {
                    if (!isNullOrUndefined(response)) {
                        beneficiaryNameHiddenInput.val(`${response.name} (${response.currency})`);
                        destinationAccountSpan.text(`${response.name} (${response.currency}) -  ${accountNumber}`);
                    } else {
                        destinationAccountSpan.text(`${accountNumber}`);
                        tranAlertHeader.text("Destination Account Not Found");
                        tranAlertText.text("Destination account was not found, please verify details and try again.");
                        toggleElementVisibility('tranAlertDiv', true);
                    }
                },
                error: function (response) {
                    destinationAccountSpan.text(`${accountNumber}`);
                    tranAlertHeader.text("Failed to get destination account details");
                    tranAlertText.text("Something went wrong looking up destination account details, please try" +
                        " again later");
                    toggleElementVisibility('tranAlertDiv', true);
                }
            });
        } else {
            destinationAccountSpan.text(`${accountNumber}`);
            tranAlertHeader.text("Failed to get destination account details");
            tranAlertText.text("Something went wrong looking up destination account details, please try" +
                " again later");
            toggleElementVisibility('tranAlertDiv', true);
        }

        return accountName;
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
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter']);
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
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter'], true);
                    twoStepCodeInput1.focus();
                }
            });
        }
    }
}

const helper = {
    populateSummary: () => {
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());

        switch (transferType) {
            case 'Internal':
                events.getAccountName(destinationAccountInput.val());
                sourceAccountSpan.text(selectedAccount.mask);
                narrationSpan.text(tranNarrationInput.val());
                currencySpan.text(selectedAccount.currency);
                amountSpan.text(formatAmount(tranAmountInput.val()));
                break;
            case 'RTGS':
                sourceAccountSpan.text(selectedAccount.mask);
                narrationSpan.text(tranNarrationInput.val());
                destinationBankSpan.text(destinationBankInput.find('option:selected').text());
                destinationBranchSpan.text(destinationBranchInput.val());
                destinationAccountSpan.text(destinationAccountInput.val());
                beneficiarySpan.text(beneficiaryNameInput.val());
                currencySpan.text(selectedAccount.currency);
                amountSpan.text(formatAmount(tranAmountInput.val()));
        }
    },
    scrollToTop: (el = '.js-step-form') => {
        el = document.querySelector(el)
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        })
    },
    getSelectedAccount(accountId) {
        return accounts.find(function (item) {
            return item.id === accountId;
        });
    },
    getTransactionRequest: () => {
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());
        switch (transferType) {
            case 'Internal':
                return {
                    type: "TRANSFER",
                    extendedType: "INTERNAL",
                    amount: tranAmountInput.val(),
                    currency: selectedAccount.currency,
                    narration: tranNarrationInput.val(),
                    //todo use account token here and validate in backend
                    sourceAccount: selectedAccount.accountNumber,
                    beneficiaryAccount: destinationAccountInput.val(),
                    beneficiaryName: beneficiaryNameHiddenInput.val()
                }
            case 'RTGS':
                return {
                    type: "TRANSFER",
                    extendedType: "RTGS",
                    amount: tranAmountInput.val(),
                    currency: selectedAccount.currency,
                    narration: tranNarrationInput.val(),
                    sourceAccount: selectedAccount.accountNumber,
                    beneficiaryBankId: destinationBankInput.val(),
                    beneficiaryBankName: destinationBankInput.find('option:selected').text(),
                    beneficiaryBranch: destinationBranchInput.val(),
                    beneficiaryAccount: destinationAccountInput.val(),
                    beneficiaryName: beneficiaryNameInput.val()
                }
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
    isTransactionReady: () => {
        switch (transferType) {
            case 'Internal':
                return areInputsValid([sourceAccountInput, destinationAccountInput, tranNarrationInput,
                    tranAmountInput, tranConfirmationSwitch]);
            case 'RTGS':
                return areInputsValid([sourceAccountInput, destinationBankInput, destinationBranchInput, destinationAccountInput, beneficiaryNameInput, tranNarrationInput,
                    tranAmountInput, tranConfirmationSwitch]);
            default:
                return false;
        }
    },
    getResendAuthTokenRequest: () => {
        return {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        }
    },
    resetAuthInputTextBox: () => {
        $('.code-input').val('');
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.initializeOtp();
    setup.onClickEvents();
    setup.initializeStepForm();
});
