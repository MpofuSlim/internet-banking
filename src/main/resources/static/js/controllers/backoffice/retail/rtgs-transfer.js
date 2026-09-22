let transferForm, sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput,
    transferFinishBtn, tranConfirmationSwitch, destinationBankInput, beneficiaryNameInput;
let imttWaiverSwitch, imttWaiverReasonInput, imttWaiverReasonDiv;
let sourceBranchToggle, sourceBranchSelect, sourceBranchSpan;
let sourceAccountSpan, sourceAccountNameSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan;
let destinationBankSpan, destinationBranchSpan, beneficiaryNameSpan, imttWaiverReasonSpan, imttWaiverReasonSpanDiv;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput;
let sourceAccountNameHiddenInput, sourceAccountCurrencyHiddenInput, sourceAccountReadOnlyInput,
    sourceAccountNameReadOnlyInput;
let authSpinnerText, tranResponseMessageHeader, tranReferenceHeader, tranAlertHeader, tranAlertText;
let authHeader;

const setup = {
    bindUI: () => {
        transferForm = $('#transferForm');
        sourceAccountInput = $('#tranSourceAccount');
        destinationAccountInput = $('#tranDestinationAccount');
        destinationBankInput = $('#transferDestinationBank');
        beneficiaryNameInput = $('#transferBeneficiaryName');
        tranAmountInput = $('#tranAmount');
        tranNarrationInput = $('#tranNarration');
        imttWaiverSwitch = $('#transferImttWaiverSwitch');
        tranConfirmationSwitch = $('#tranConfirmationSwitch');
        imttWaiverReasonInput = $('#transferImttWaiverReason');
        imttWaiverReasonSpan = $('#imttWaiverReasonSpan');
        transferFinishBtn = $('#transferFinishBtn');
        sourceAccountSpan = $('#sourceAccountSpan');
        destinationAccountSpan = $('#destinationAccountSpan');
        narrationSpan = $('#narrationSpan');
        currencySpan = $('#currencySpan');
        amountSpan = $('#amountSpan');
        authHeader = $('#authHeader');
        destinationBankSpan = $('#destinationBankSpan');
        destinationBranchSpan = $('#destinationBranchSpan');
        beneficiaryNameSpan = $('#beneficiaryNameSpan');
        sourceAccountNameSpan = $('#sourceAccountNameSpan');
        tranIdHiddenInput = $('#tranIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        sourceAccountNameHiddenInput = $('#sourceAccountNameHiddenInput');
        sourceAccountCurrencyHiddenInput = $('#sourceAccountCurrencyHiddenInput');
        sourceAccountReadOnlyInput = $('#sourceAccountReadOnly');
        sourceAccountNameReadOnlyInput = $('#sourceAccountNameReadOnly');
        sourceBranchToggle = $('#sourceBranchToggle');
        sourceBranchSelect = $('#sourceBranchSelect');
        sourceBranchSpan = $('#sourceBranchSpan');
        authSpinnerText = $('#authSpinnerText');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
        tranAlertText = $('#tranAlertText');
        tranAlertHeader = $('#tranAlertHeader');
    },
    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select')
        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("transferStepFormProgress").style.display = 'none'
                document.getElementById("transferStepFormContent").style.display = 'none'
                document.getElementById("transferStepSuccessMessage").style.display = 'block'
                events.approveTransaction();
            },
            onNextStep: function () {
                //check if tran is ready to initiate
                if (!helper.isAccountAuthDone()) {
                    events.getAccountDetails(sourceAccountInput.val());
                } else if (helper.isTransactionReady()) {
                    events.initiateTransaction();
                } else {
                    helper.populateSummary();
                }

                helper.scrollToTop();
            },
            onPrevStep: function () {
                helper.resetSourceAccountState();
                tranConfirmationSwitch.prop('checked', false);
                imttWaiverSwitch.prop('checked', false);
                toggleElementsVisibility(['tranFinishFooter', 'imttWaiverReasonDiv', 'imttWaiverReasonSpanDiv']);
                toggleElementsVisibility(['transferFinishBtn', 'tranDeferAuthBtn', 'transferAuthorizeBtn', 'transferAuthorizeDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementsVisibility(['tranAlertDiv', 'tranSummaryContinueBtn', 'tranConfirmationSwitchDiv']);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("");
                helper.scrollToTop();
            }
        }));

        tranAmountInput.on('input', function () {
            let value = $(this).val();
            let regex = /^\d+(\.\d{0,2})?$/;
            if (regex.test(value)) {
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                $(this).removeClass('is-valid').addClass('is-invalid');
            }
        });

        imttWaiverSwitch.on('change', function () {
            if (this.checked) {
                toggleElementVisibility('imttWaiverReasonDiv', true);
            } else {
                toggleElementVisibility('imttWaiverReasonDiv', false);
            }
        });

        sourceBranchToggle.on('change', function () {
            const show = this.checked;
            toggleElementVisibility('sourceBranchSelectDiv', show);
            sourceBranchSelect.prop('required', show);
            if (!show) {
                const ts = sourceBranchSelect[0]?.tomselect;
                if (ts) ts.clear(true);
            }
        });
    },
}

const events = {
    initiateTransaction: () => {
        let URL = '/api/back-office/transactions/initiate';
        let httpMethod = 'POST';
        const tranRequest = helper.getTransactionRequest();

        if (!isNullOrUndefined(tranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(tranRequest),
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        authHeader.text("Transaction Initiated");
                        transferFinishBtn.attr('href', `/back-office/transactions/${response.resourceId}`);
                        toggleElementsVisibility(['authSpinnerDiv', 'tranAuthImageDiv']);
                        toggleElementsVisibility(['transferFinishBtn', 'tranFinishFooter', 'tranInitiatedImageDiv'], true);
                        authSpinnerText.text(response.responseDescription);
                    } else if (!isNullOrUndefined(response.resourceId)) {
                        // Transaction initiated but pending authorization from another user
                        authHeader.text("Transaction Initiated");
                        transferFinishBtn.attr('href', `/back-office/transactions/${response.resourceId}`);
                        toggleElementsVisibility(['authSpinnerDiv', 'tranAuthImageDiv']);
                        toggleElementsVisibility(['transferFinishBtn', 'tranFinishFooter', 'tranInitiatedImageDiv'], true);
                        authSpinnerText.text(response.responseDescription);
                    } else {
                        authHeader.text("Failed to initiate request");
                        toggleElementVisibility('authSpinnerDiv');
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (xhr) {
                    authHeader.text("Failed to initiate request");
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    const message = getSafeErrorMessage(xhr, 'Failed to initiate transfer.');
                    authSpinnerText.text(message);
                }
            });
        }
    },
    getAccountDetails: (accountNumber) => {

        if (!isNullOrUndefined(accountNumber)) {
            helper.resetSourceAccountState();
            $.ajax({
                type: "GET",
                url: `/api/back-office/accounts/${accountNumber}/details`,
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        let accountName = response.firstName + ' ' + response.lastName;
                        sourceAccountNameHiddenInput.val(accountName).trigger("change");
                        sourceAccountNameSpan.text(accountName);
                        sourceAccountSpan.text(response.accountNumber);
                        sourceAccountReadOnlyInput.val(response.accountNumber + ' (' + response.currency + ')').trigger("change");
                        sourceAccountNameReadOnlyInput.val(accountName).trigger("change");
                        sourceAccountCurrencyHiddenInput.val(response.currency).trigger("change");
                        helper.applyBranchToggleVisibility(response.branchId);
                        toggleElementVisibility('tranAlertDiv', false);
                        toggleElementsVisibility(['transferDetailsDiv', 'transferDetailsStep', 'tranDetailsContinueBtn'], true);
                        toggleElementVisibility('accAuthProcessingDiv');
                    } else {
                        tranAlertHeader.text("Source account not found");
                        tranAlertText.text("We could not find the source account, please verify and try again.");
                        toggleElementVisibility('accAuthProcessingDiv');
                        toggleElementVisibility('transferDetailsDiv', false);
                        toggleElementVisibility('tranAlertDiv', true);
                    }
                },
                error: function (response) {
                    toggleElementVisibility('accAuthProcessingDiv');
                    tranAlertHeader.text("Failed to get source account details");
                    tranAlertText.text("Something went wrong looking up source account details, please try" +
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
    }
}

const helper = {
    populateSummary: () => {
        destinationBankSpan.text(destinationBankInput.find('option:selected').text());
        beneficiaryNameSpan.text(beneficiaryNameInput.val());
        toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
        destinationAccountSpan.text(destinationAccountInput.val());
        narrationSpan.text(tranNarrationInput.val());
        currencySpan.text(sourceAccountCurrencyHiddenInput.val());
        // currencySpan already shows the code — bare number avoids doubling a "$" onto it
        amountSpan.text(formatAmount(tranAmountInput.val(), ''));

        if (imttWaiverSwitch.is(':checked')) {
            imttWaiverReasonSpan.text(imttWaiverReasonInput.find('option:selected').text());
            toggleElementVisibility('imttWaiverReasonSpanDiv', true);
        }

        const branchCode = helper.getSelectedSourceBranch();
        if (branchCode) {
            sourceBranchSpan.text(sourceBranchSelect.find('option:selected').text());
            toggleElementVisibility('sourceBranchSummaryItem', true);
        } else {
            toggleElementVisibility('sourceBranchSummaryItem', false);
        }
    },
    getSelectedSourceBranch: () => {
        if (sourceBranchToggle && sourceBranchToggle.is(':checked') && sourceBranchSelect.val()) {
            return sourceBranchSelect.val();
        }
        return null;
    },
    resetSourceAccountState: () => {
        sourceAccountReadOnlyInput.val('');
        sourceAccountNameReadOnlyInput.val('');
        sourceAccountNameHiddenInput.val('');
        sourceAccountCurrencyHiddenInput.val('');
        sourceAccountNameSpan.text('');
        sourceAccountSpan.text('');
        helper.applyBranchToggleVisibility(null);
        toggleElementVisibility('tranAlertDiv', false);
        toggleElementVisibility('transferDetailsDiv', false);
        toggleElementVisibility('accAuthProcessingDiv', true);
    },
    applyBranchToggleVisibility: (branchId) => {
        if (!sourceBranchToggle || sourceBranchToggle.length === 0) return;
        const hasBranch = !isNullOrUndefined(branchId) && String(branchId).trim().length > 0;
        if (!hasBranch) {
            toggleElementVisibility('sourceBranchSwitchDiv', true);
        } else {
            toggleElementVisibility('sourceBranchSwitchDiv', false);
            sourceBranchToggle.prop('checked', false);
            toggleElementVisibility('sourceBranchSelectDiv', false);
            sourceBranchSelect.prop('required', false);
            const ts = sourceBranchSelect[0]?.tomselect;
            if (ts) ts.clear(true);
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
    getTransactionRequest: () => {
        const request = {
            type: "TRANSFER",
            extendedType: "RTGS",
            amount: tranAmountInput.val(),
            currency: sourceAccountCurrencyHiddenInput.val(),
            narration: tranNarrationInput.val(),
            sourceAccountId: sourceAccountInput.val(),
            sourceAccountName: sourceAccountNameHiddenInput.val(),
            beneficiaryAccount: destinationAccountInput.val(),
            beneficiaryBankId: destinationBankInput.val(),
            beneficiaryBankName: destinationBankInput.find('option:selected').text(),
            beneficiaryName: beneficiaryNameInput.val()
        };

        if (imttWaiverSwitch.is(':checked')) {
            request.imttWaived = true;
            request.imttWaiverReason = imttWaiverReasonInput.find('option:selected').text();
        }

        const branchCode = helper.getSelectedSourceBranch();
        if (branchCode) {
            request.sourceAccountBranch = branchCode;
        }

        return request;
    },
    isTransactionReady: () => {
        return areInputsValid([sourceAccountInput, sourceAccountReadOnlyInput, sourceAccountNameReadOnlyInput,
            sourceAccountCurrencyHiddenInput, destinationBankInput, destinationAccountInput, beneficiaryNameInput,
            tranNarrationInput, tranAmountInput, tranConfirmationSwitch]);
    },
    isAccountAuthDone: () => {
        return areInputsValid([sourceAccountInput, sourceAccountReadOnlyInput, sourceAccountNameReadOnlyInput, sourceAccountCurrencyHiddenInput]);
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeComponents();
});
