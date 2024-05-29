let transferForm, sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput, viewTransactionBtn;
let tranConfirmationSwitch, transferFinishBtn, destinationBankInput, beneficiaryNameInput, destinationBranchInput;
let sourceAccountSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan, verificationCodeSpan;
let destinationBankSpan, destinationBranchSpan, beneficiarySpan;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput, beneficiaryNameHiddenInput;
let twoStepCodeInput1, twoStepCodeInput2, twoStepCodeInput3, twoStepCodeInput4, twoStepCodeInput5, twoStepCodeInput6;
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
        transferFinishBtn = $('#transferFinishBtn');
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
        twoStepCodeInput2 = $('#twoStepCodeInput2');
        twoStepCodeInput3 = $('#twoStepCodeInput3');
        twoStepCodeInput4 = $('#twoStepCodeInput4');
        twoStepCodeInput5 = $('#twoStepCodeInput5');
        twoStepCodeInput6 = $('#twoStepCodeInput6');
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
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementVisibility('tranAlertDiv');
                toggleProperty('transferFinishBtn', 'disabled', 'disabled', true);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("Processing...");
                helper.scrollToTop();
            }
        });
    },
    initializeInputMask: () => {
        HSCore.components.HSMask.init('.js-input-mask');
    },
    onClickEvents: () => {
        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken();
        });

        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken();
        });

        $(document).on('click', '.transferCancelBtn', function () {
            events.cancelTransaction();
        });
    }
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
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('transferFinishBtn', 'disabled');
                        toggleProperty('transferCancelBtn', 'disabled');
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
    cancelTransaction: () => {
        let URL = '/api/transaction/cancel';
        let httpMethod = 'POST';
        const cancelTranRequest = helper.getTranCancelRequest();

        if (!isNullOrUndefined(cancelTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(cancelTranRequest),
                success: function () {
                    window.location.href = `/transactions/${tranIdHiddenInput.val()}`;
                },
                error: function (response) {
                    displayToaster('Request failed', response.responseText, 'error');
                }
            });
        }
    },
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
            token: `${twoStepCodeInput1.val()}${twoStepCodeInput2.val()}${twoStepCodeInput3.val()}${twoStepCodeInput4.val()}${twoStepCodeInput5.val()}${twoStepCodeInput6.val()}`,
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
    getTranCancelRequest: () => {
        return {
            requestId: tranIdHiddenInput.val()
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.onClickEvents();
    setup.initializeStepForm();
    setup.initializeInputMask();
});
