let transferForm, sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput, viewTransactionBtn,
    transferFinishBtn, tranConfirmationSwitch, destinationBankInput, beneficiaryNameInput;
let imttWaiverSwitch, imttWaiverReasonInput, imttWaiverReasonDiv, includeBeneficiaryDetailsSwitch;
let sourceAccountSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan, verificationCodeSpan;
let destinationBankSpan, destinationBranchSpan, beneficiaryNameSpan, imttWaiverReasonSpan, imttWaiverReasonSpanDiv;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput;
let beneficiaryNameHiddenInput, beneficiaryAccountHiddenInput;
let twoStepCodeInput1, authCodeInput;
let authSpinnerText, tranResponseMessageHeader, tranReferenceHeader, tranAlertHeader, tranAlertText;
let authHeader, deliveryChannelSpan;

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
        includeBeneficiaryDetailsSwitch = $('#includeBeneficiaryDetailsSwitch');
        imttWaiverReasonInput = $('#transferImttWaiverReason');
        imttWaiverReasonSpan = $('#imttWaiverReasonSpan');
        viewTransactionBtn = $('#viewTransactionBtn');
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
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tranIdHiddenInput = $('#tranIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        beneficiaryNameHiddenInput = $('#beneficiaryNameHiddenInput');
        beneficiaryAccountHiddenInput = $('#beneficiaryAccountHiddenInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
        authSpinnerText = $('#authSpinnerText');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
        tranAlertText = $('#tranAlertText');
        tranAlertHeader = $('#tranAlertHeader');
        deliveryChannelSpan = $('#deliveryChannelSpan');
    },
    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select')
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
                authHeader.text("Processing Request");
                tranConfirmationSwitch.prop('checked', false);
                imttWaiverSwitch.prop('checked', false);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter', 'imttWaiverReasonDiv', 'imttWaiverReasonSpanDiv']);
                toggleElementsVisibility(['transferFinishBtn', 'tranDeferAuthBtn', 'transferAuthorizeBtn', 'transferAuthorizeDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementsVisibility(['tranAlertDiv', 'tranSummaryContinueBtn', 'tranConfirmationSwitchDiv']);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("");
                helper.scrollToTop();
            }
        });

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
    },
    onClickEvents: () => {
        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken(false);
        });

        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            events.resendAuthToken(true);
        });

        $(document).on('click', '.tranDeferAuthBtn', function () {
            window.location.href = `/transactions/${tranIdHiddenInput.val()}`;
        });
    }
}

const events = {
    initiateTransaction: () => {
        let URL = '/api/client/transaction/initiate';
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
                        actionIdHiddenInput.val(response.actionId);
                        tranIdHiddenInput.val(response.resourceId);
                        tokenReferenceHiddenInput.val(response.reference);
                        viewTransactionBtn.attr('href', `/transactions/${response.resourceId}`);

                        toggleElementsVisibility(['tranDeferAuthBtn', 'transferAuthorizeBtn', 'transferAuthorizeDiv'], true)
                        toggleElementsVisibility(['tranFinishFooter'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');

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
                        authHeader.text("Transaction Initiated");
                        transferFinishBtn.attr('href', `/transactions/${response.resourceId}`);
                        toggleElementsVisibility(['authSpinnerDiv', 'tranAuthImageDiv']);
                        toggleElementsVisibility(['transferFinishBtn', 'tranFinishFooter', 'tranInitiatedImageDiv'], true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (xhr) {
                    authHeader.text("Failed to initiate request");
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    const message = getSafeErrorMessage(xhr);
                    authSpinnerText.text(message);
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
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        tranReferenceHeader.text(`Reference: ${response.reference}`);
                        tranResponseMessageHeader.text("Your transfer was successful!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranProofOfPaymentParagraph', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else {
                        tranResponseMessageHeader.text(`Request failed: ${response.responseDescription}`)
                        toggleElementVisibility('tranResponseDisplayDiv', true);
                        toggleElementVisibility('tranProcessingDisplayDiv');
                    }
                },
                error: function (xhr) {
                    toggleElementsVisibility(['tranResponseDisplayDiv'], true);
                    toggleElementVisibility('tranProcessingDisplayDiv');
                    const message = getSafeErrorMessage(xhr, 'Transfer approval failed. Please try again.');
                    tranResponseMessageHeader.text(`Request failed: ${message}`);
                }
            });
        }
    },
    getAccountDetails: (accountNumber) => {
        let accountName = "";
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());

        if (!isNullOrUndefined(accountNumber)) {
            $.ajax({
                type: "GET",
                url: `/api/client/${clientId}/account/${accountNumber}/inquiry?currency=${selectedAccount.currency}`,
                success: function (response) {
                    if (!isNullOrUndefined(response) && !isNullOrUndefined(response.currency) && !isNullOrUndefined(response.accountNumber)) {
                        //validate selected account currency and destination account currency
                        if (selectedAccount.currency === response.currency) {
                            beneficiaryNameHiddenInput.val(response.name);
                            beneficiaryAccountHiddenInput.val(response.accountNumber);
                            beneficiaryNameSpan.text(response.name);
                            toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
                        } else {
                            tranAlertHeader.text("Cross currency not allowed");
                            tranAlertText.html('Source account currency (<span class="currency-source"></span>) differs from beneficiary account currency (<span class="currency-dest"></span>).<br>Please verify and try again.');
                            tranAlertText.find('.currency-source').text(selectedAccount.currency);
                            tranAlertText.find('.currency-dest').text(response.currency);
                            toggleElementVisibility('tranAlertDiv', true);
                        }
                    } else {
                        tranAlertHeader.text("Beneficiary account not found");
                        tranAlertText.text("We could not find the beneficiary account, please verify and try again.");
                        toggleElementVisibility('tranAlertDiv', true);
                    }
                },
                error: function (response) {
                    destinationAccountSpan.text(`${accountNumber}`);
                    tranAlertHeader.text("Failed to get beneficiary account details");
                    tranAlertText.text("Something went wrong looking up beneficiary account details, please try" +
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
    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/client/transaction/resendToken';

        if (useAlternateChannel) {
            URL = '/api/client/transaction/resendToken/alternateChannel';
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
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter']);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        displayToaster('Request processed', response.responseDescription, 'success');

                        if (useAlternateChannel) {
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                        }

                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to resend code. Please try again.');
                    displayToaster('Request failed', message, 'error');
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

        switch (transferType) {
            case 'Internal':
                events.getAccountDetails(destinationAccountInput.val());
                break;
            case 'RTGS':
                destinationBankSpan.text(destinationBankInput.find('option:selected').text());
                beneficiaryNameSpan.text(beneficiaryNameInput.val());
                toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
        }

        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());
        sourceAccountSpan.text(selectedAccount.mask);
        destinationAccountSpan.text(destinationAccountInput.val());
        narrationSpan.text(tranNarrationInput.val());
        currencySpan.text(selectedAccount.currency);
        amountSpan.text(formatAmount(tranAmountInput.val()));

        if (imttWaiverSwitch.is(':checked')) {
            imttWaiverReasonSpan.text(imttWaiverReasonInput.find('option:selected').text());
            toggleElementVisibility('imttWaiverReasonSpanDiv', true);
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

        const commonProperties = {
            type: "TRANSFER",
            amount: tranAmountInput.val(),
            currency: selectedAccount.currency,
            narration: tranNarrationInput.val(),
            sourceAccountId: selectedAccount.id,
            beneficiaryAccount: destinationAccountInput.val(),
            beneficiaryDetailsOnStatement: includeBeneficiaryDetailsSwitch.is(':checked')
        };

        if (imttWaiverSwitch.is(':checked')) {
            commonProperties.imttWaived = true;
            commonProperties.imttWaiverReason = imttWaiverReasonInput.find('option:selected').text();
        }

        if ('Internal' === transferType &&
            !isNullOrUndefined(beneficiaryAccountHiddenInput.val()) &&
            commonProperties.beneficiaryAccount !== beneficiaryAccountHiddenInput.val()) {
            commonProperties.beneficiaryAccount = beneficiaryAccountHiddenInput.val();
            commonProperties.beneficiaryMsisdn = destinationAccountInput.val();
        }

        switch (transferType) {
            case 'Internal':
                return {
                    ...commonProperties,
                    extendedType: "INTERNAL",
                    beneficiaryName: beneficiaryNameHiddenInput.val()
                }
            case 'RTGS':
                return {
                    ...commonProperties,
                    extendedType: "RTGS",
                    beneficiaryBankId: destinationBankInput.val(),
                    beneficiaryBankName: destinationBankInput.find('option:selected').text(),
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
                return areInputsValid([sourceAccountInput, destinationBankInput, destinationAccountInput, beneficiaryNameInput, tranNarrationInput,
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
    initializeCsrf();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeComponents();
});
