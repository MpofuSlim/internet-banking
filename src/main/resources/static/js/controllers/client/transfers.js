let transferForm, sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput,
    tranConfirmationSwitch, transferFinishBtn;
let sourceAccountSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan, verificationCodeSpan;
let actionIdHiddenInput, tokenReferenceHiddenInput;
let twoStepCodeInput1, twoStepCodeInput2, twoStepCodeInput3, twoStepCodeInput4, twoStepCodeInput5, twoStepCodeInput6;
let authSpinnerText, tranResponseMessageHeader, tranReferenceHeader;

const setup = {
    bindUI: () => {
        transferForm = $('#transferForm');
        sourceAccountInput = $('#tranSourceAccount');
        destinationAccountInput = $('#tranDestinationAccount');
        tranAmountInput = $('#tranAmount');
        tranNarrationInput = $('#tranNarration');
        tranConfirmationSwitch = $('#tranConfirmationSwitch');
        transferFinishBtn = $('#transferFinishBtn');
        sourceAccountSpan = $('#sourceAccountSpan');
        destinationAccountSpan = $('#destinationAccountSpan');
        narrationSpan = $('#narrationSpan');
        currencySpan = $('#currencySpan');
        amountSpan = $('#amountSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        twoStepCodeInput2 = $('#twoStepCodeInput2');
        twoStepCodeInput3 = $('#twoStepCodeInput3');
        twoStepCodeInput4 = $('#twoStepCodeInput4');
        twoStepCodeInput5 = $('#twoStepCodeInput5');
        twoStepCodeInput6 = $('#twoStepCodeInput6');
        authSpinnerText = $('#authSpinnerText');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
    },
    initializeStepForm: () => {
        HSBsDropdown.init()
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
                toggleProperty('transferFinishBtn', 'disabled', 'disabled', true);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("Processing...");
                helper.scrollToTop();
            }
        })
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
                        tokenReferenceHiddenInput.val(response.reference);
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('transferFinishBtn', 'disabled');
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
                        tranReferenceHeader.text(`Reference: ${response.reference}`);
                        tranResponseMessageHeader.text("Your transfer was successful!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranProofOfPaymentParagraph', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else {
                        tranResponseMessageHeader.text(`Your transfer failed with: ${response.responseDescription}`)
                        toggleElementVisibility('tranResponseDisplayDiv', true);
                        toggleElementVisibility('tranProcessingDisplayDiv');
                    }
                },
                error: function (response) {
                    toggleElementsVisibility(['tranResponseDisplayDiv'], true);
                    toggleElementVisibility('tranProcessingDisplayDiv');
                    tranResponseMessageHeader.text(response.responseText)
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
                sourceAccountSpan.text(selectedAccount.mask);
                destinationAccountSpan.text(destinationAccountInput.val());
                narrationSpan.text(tranNarrationInput.val());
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
                    sourceAccount: selectedAccount.accountNumber,
                    destinationAccount: destinationAccountInput.val()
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
            default:
                return false;
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.initializeStepForm();
});
