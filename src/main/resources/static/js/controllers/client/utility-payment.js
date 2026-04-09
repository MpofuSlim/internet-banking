/**
 * Generic Utility Payment — config-driven from paymentConfig object.
 * Supports two flows:
 *   1. Free-amount (amountLocked=false): Source Account → Identifier → Amount → Summary → Auth
 *   2. Fixed-amount (amountLocked=true):  Identifier → Inquiry → Summary + Source Account (filtered) → Auth
 *
 * Fixed-amount uses HSStepForm's preventNextStep to block step transition until inquiry succeeds.
 *
 * Config (from server):
 *   paymentConfig.provider        — e.g. "ZIMRA"
 *   paymentConfig.providerProduct — e.g. "DOMESTIC_TAX" / "CUSTOMS_DUTY"
 *   paymentConfig.paymentTitle    — e.g. "ZIMRA Domestic Tax"
 *   paymentConfig.identifierLabel — e.g. "TIN Number" / "Assessment Number"
 *   paymentConfig.amountLocked    — false (free entry) / true (from inquiry)
 *   paymentConfig.clientId
 *   paymentConfig.authType
 *   accounts[]                    — from server model
 */

let sourceAccountInput, identifierInput, amountInput, step1ContinueBtn;
let fixedSourceAccountSelect;
let confirmationSwitch, summaryContinueBtn;
let paymentAuthorizeBtn, paymentDeferAuthBtn, paymentFinishBtn;
let authHeader, authSpinnerText, authSpinnerDiv, authCodeInput;
let verificationCodeSpan, deliveryChannelSpan;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput;
let viewTransactionBtn, paymentReferenceHeader, paymentResponseMessageHeader;
let twoStepCodeInput1;

let inquiryResponse = null;

const setup = {
    bindUI: () => {
        sourceAccountInput = $('#sourceAccountInput');
        identifierInput = $('#identifierInput');
        amountInput = $('#amountInput');
        step1ContinueBtn = $('#step1ContinueBtn');
        confirmationSwitch = $('#confirmationSwitch');
        summaryContinueBtn = $('#summaryContinueBtn');
        paymentAuthorizeBtn = $('#paymentAuthorizeBtn');
        paymentDeferAuthBtn = $('#paymentDeferAuthBtn');
        paymentFinishBtn = $('#paymentFinishBtn');
        authHeader = $('#authHeader');
        authSpinnerText = $('#authSpinnerText');
        authSpinnerDiv = $('#authSpinnerDiv');
        authCodeInput = $('#authCodeInput');
        verificationCodeSpan = $('#verificationCodeSpan');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tranIdHiddenInput = $('#tranIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        viewTransactionBtn = $('#viewTransactionBtn');
        paymentReferenceHeader = $('#paymentReferenceHeader');
        paymentResponseMessageHeader = $('#paymentResponseMessageHeader');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
    },

    initializeComponents: () => {
        HSBsDropdown.init();

        // Free-amount: init TomSelect on step 1 source account
        if (!paymentConfig.amountLocked) {
            HSCore.components.HSTomSelect.init('.js-select');
        }

        // Fixed-amount: init TomSelect on step 2 source account
        if (paymentConfig.amountLocked && $('#fixedSourceAccountInput').length) {
            fixedSourceAccountSelect = new TomSelect('#fixedSourceAccountInput', {
                placeholder: 'Select an account...'
            });
        }

        new HSStepForm('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            preventNextStep: function () {
                // Fixed-amount: block step 1→2 until inquiry succeeds
                if (paymentConfig.amountLocked && !inquiryResponse) {
                    return new Promise(function (resolve, reject) {
                        events.verifyIdentifier(resolve, reject);
                    });
                }
                return new Promise(function (resolve) { resolve(); });
            },
            finish: () => {
                document.getElementById("utilityStepFormProgress").style.display = 'none';
                document.getElementById("utilityStepFormContent").style.display = 'none';
                document.getElementById("paymentStepSuccessMessage").style.display = 'block';
                events.approvePayment();
            },
            onNextStep: function () {
                if (!paymentConfig.amountLocked && !inquiryResponse) {
                    // Free-amount: run inquiry on step 1→2
                    events.verifyIdentifier();
                } else if (helper.isPaymentReady()) {
                    events.initiatePayment();
                } else {
                    helper.populateSummary();
                }
                helper.scrollToTop();
            },
            onPrevStep: function () {
                confirmationSwitch.prop('checked', false);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'paymentFinishFooter']);
                toggleElementsVisibility(['paymentFinishBtn', 'paymentDeferAuthBtn', 'paymentAuthorizeBtn', 'paymentAuthorizeDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("");
                toggleElementVisibility('noAuthDisplayDiv');
                inquiryResponse = null;

                // Fixed-amount: reset inquiry state on step 1
                if (paymentConfig.amountLocked) {
                    toggleElementVisibility('inquiryProcessingDiv');
                    toggleElementVisibility('inquiryErrorDiv');
                }

                helper.scrollToTop();
            }
        });

        // OTP code input auto-advance
        $('.code-input').on('input', function () {
            authCodeInput.val('');
            if (this.value.length === this.maxLength || this.value > 9) {
                $(this).parent().parent().next().find('.code-input').focus();
            }
            var fullCode = '';
            $('.code-input').each(function () { fullCode += $(this).val(); });
            authCodeInput.val(fullCode);
        });

        // Resend token buttons
        $('.resentTokenBtn').on('click', function () { events.resendAuthToken(false); });
        $('.resentTokenAlternateChannelBtn').on('click', function () { events.resendAuthToken(true); });

        // Defer auth button
        paymentDeferAuthBtn.on('click', function () {
            window.location.href = '/transactions/' + tranIdHiddenInput.val();
        });
    }
};

const events = {
    /**
     * For fixed-amount: resolve/reject control whether HSStepForm advances.
     * For free-amount: resolve/reject are not passed (fire-and-forget from onNextStep).
     */
    verifyIdentifier: (resolve, reject) => {
        var identifier = identifierInput.val().trim();
        if (!identifier) {
            if (reject) reject();
            return;
        }

        if (paymentConfig.amountLocked) {
            toggleElementVisibility('inquiryErrorDiv');
            toggleElementVisibility('inquiryProcessingDiv', true);
            disableFormSubmit(true, step1ContinueBtn);
        }

        var selectedAccount = helper.getSelectedAccount();
        var currency = selectedAccount ? selectedAccount.currency : null;

        $.ajax({
            type: 'POST',
            url: '/api/client/utility/inquiry',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                provider: paymentConfig.provider,
                providerProduct: paymentConfig.providerProduct,
                destinationAccount: identifier,
                currency: currency
            }),
            success: function (response) {
                if (response.responseCode === '000') {
                    var data = response.additionalData || {};
                    inquiryResponse = response;

                    if (paymentConfig.amountLocked) {
                        toggleElementVisibility('inquiryProcessingDiv');
                        helper.filterAccountsByCurrency(data.CURRENCY_CODE || '');
                    }

                    helper.populateSummary();
                    if (resolve) resolve();
                } else {
                    if (paymentConfig.amountLocked) {
                        toggleElementVisibility('inquiryProcessingDiv');
                        var now = moment().format("DD MMM YYYY HH:mm");
                        var reference = response.reference || response.upstreamReference || '';

                        $('#inquiryErrorIdentifier').text(identifier);
                        $('#inquiryErrorTimestamp').text(now);
                        $('#inquiryErrorMessage').text(response.responseDescription || 'Inquiry failed');

                        if (reference) {
                            $('#inquiryErrorReference').text(reference);
                            toggleElementVisibility('inquiryErrorReferenceRow', true);
                        } else {
                            toggleElementVisibility('inquiryErrorReferenceRow');
                        }

                        toggleElementVisibility('inquiryErrorDiv', true);
                    } else {
                        var message = response.responseDescription || 'Verification failed';
                        displayToaster('Verification Failed', message, 'error');
                    }
                    if (reject) reject();
                }
            },
            error: function (xhr) {
                if (paymentConfig.amountLocked) {
                    toggleElementVisibility('inquiryProcessingDiv');
                }
                var message = getSafeErrorMessage(xhr, 'Verification failed');
                displayToaster('Error', message, 'error');
                if (reject) reject();
            },
            complete: function () {
                if (paymentConfig.amountLocked) {
                    disableFormSubmit(false, step1ContinueBtn);
                }
            }
        });
    },

    initiatePayment: () => {
        var request = helper.getPaymentRequest();
        if (isNullOrUndefined(request)) return;

        $.ajax({
            type: 'POST',
            url: '/api/client/transaction/initiate',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    actionIdHiddenInput.val(response.actionId);
                    tranIdHiddenInput.val(response.resourceId);
                    tokenReferenceHiddenInput.val(response.reference);
                    viewTransactionBtn.attr('href', '/transactions/' + response.resourceId);

                    toggleElementsVisibility(['paymentDeferAuthBtn', 'paymentAuthorizeBtn', 'paymentAuthorizeDiv'], true);
                    toggleElementVisibility('paymentFinishFooter', true);
                    toggleElementVisibility('authProcessingDisplayDiv');

                    if (response.twoFactorAuthEnabled) {
                        authHeader.text("2-Step Payment Authorization");
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        $('.resentTokenBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        $('.resentTokenAlternateChannelBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        twoStepCodeInput1.focus();
                    } else {
                        authHeader.text("Payment Authorization");
                        toggleElementVisibility('noAuthDisplayDiv', true);
                    }
                } else {
                    authHeader.text("Payment Initiated");
                    paymentFinishBtn.attr('href', '/transactions/' + response.resourceId);
                    toggleElementsVisibility(['authSpinnerDiv', 'paymentAuthImageDiv']);
                    toggleElementsVisibility(['paymentFinishBtn', 'paymentFinishFooter', 'paymentInitiatedImageDiv'], true);
                    authSpinnerText.text(response.responseDescription);
                }
            },
            error: function (xhr) {
                authHeader.text("Failed to initiate request");
                toggleElementVisibility('authSpinnerDiv');
                manageElementClass(authSpinnerText, 'text-primary');
                manageElementClass(authSpinnerText, 'text-danger', true);
                var message = getSafeErrorMessage(xhr, 'Failed to initiate payment. Please try again.');
                authSpinnerText.text(message);
            }
        });
    },

    approvePayment: () => {
        var request = helper.getApprovalRequest();
        if (isNullOrUndefined(request)) return;

        disableFormSubmit(true, paymentAuthorizeBtn);

        $.ajax({
            type: 'POST',
            url: '/api/client/transaction/approve',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function (response) {
                toggleElementVisibility('paymentProcessingDisplayDiv');
                toggleElementVisibility('paymentResponseDisplayDiv', true);

                if (isSuccessfulResponse(response)) {
                    paymentReferenceHeader.text('Reference: ' + response.reference);
                    paymentResponseMessageHeader.text('Your payment was successful!');
                    toggleElementsVisibility(['paymentReferenceHeader', 'paymentSuccessImageDiv'], true);
                    toggleElementVisibility('paymentErrorImageDiv');
                } else {
                    paymentResponseMessageHeader.text('Request failed: ' + response.responseDescription);
                }
            },
            error: function (xhr) {
                toggleElementVisibility('paymentProcessingDisplayDiv');
                toggleElementVisibility('paymentResponseDisplayDiv', true);
                var message = getSafeErrorMessage(xhr, 'Payment approval failed. Please try again.');
                paymentResponseMessageHeader.text('Request failed: ' + message);
            },
            complete: function () {
                disableFormSubmit(false, paymentAuthorizeBtn);
            }
        });
    },

    resendAuthToken: (useAlternateChannel) => {
        var url = useAlternateChannel
            ? '/api/client/transaction/resendToken/alternateChannel'
            : '/api/client/transaction/resendToken';

        var request = {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        };

        $.ajax({
            type: 'POST',
            url: url,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            beforeSend: function () {
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'paymentFinishFooter']);
            },
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    verificationCodeSpan.text(response.reference);
                    deliveryChannelSpan.text(response.deliveryChannel);
                    actionIdHiddenInput.val(response.actionId);
                    tokenReferenceHiddenInput.val(response.reference);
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
                var message = getSafeErrorMessage(xhr, 'Failed to resend code. Please try again.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                toggleElementVisibility('authProcessingDisplayDiv');
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'paymentFinishFooter'], true);
                twoStepCodeInput1.focus();
            }
        });
    }
};

const helper = {
    populateSummary: () => {
        var data = inquiryResponse ? (inquiryResponse.additionalData || {}) : {};

        $('#summaryIdentifier').text(identifierInput.val());
        $('#summaryTaxpayerName').text(data.BILL_DETAILS || 'N/A');

        if (paymentConfig.amountLocked) {
            $('#summaryCurrency').text(data.CURRENCY_CODE || '');
            $('#summaryAmount').text(formatAmount(data.BILL_AMOUNT || '0'));
        } else {
            var selectedAccount = helper.getSelectedAccount();
            $('#summarySourceAccount').text(selectedAccount ? selectedAccount.mask : '');
            $('#summaryCurrency').text(selectedAccount ? selectedAccount.currency : '');
            $('#summaryAmount').text(formatAmount(amountInput.val()));
        }
    },

    filterAccountsByCurrency: (currency) => {
        if (!fixedSourceAccountSelect || !currency) return;

        fixedSourceAccountSelect.clear();
        fixedSourceAccountSelect.clearOptions();

        accounts.forEach(function (account) {
            if (account.currency === currency) {
                fixedSourceAccountSelect.addOption({
                    value: account.id,
                    text: account.mask + ' - ' + account.currency
                });
            }
        });

        fixedSourceAccountSelect.refreshOptions(false);

        // Auto-select if only one matching account
        var matching = accounts.filter(function (a) { return a.currency === currency; });
        if (matching.length === 1) {
            fixedSourceAccountSelect.setValue(matching[0].id);
        }
    },

    scrollToTop: (el) => {
        el = document.querySelector(el || '.js-step-form');
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        });
    },

    getSelectedAccount: () => {
        if (paymentConfig.amountLocked) {
            var accountId = fixedSourceAccountSelect ? fixedSourceAccountSelect.getValue() : '';
            return accounts.find(function (item) { return item.id === accountId; });
        }
        var accountId = sourceAccountInput.val();
        return accounts.find(function (item) { return item.id === accountId; });
    },

    getPaymentRequest: () => {
        var selectedAccount = helper.getSelectedAccount();
        var data = inquiryResponse ? (inquiryResponse.additionalData || {}) : {};
        var amount = paymentConfig.amountLocked ? (data.BILL_AMOUNT || '0') : amountInput.val();
        var currency = paymentConfig.amountLocked ? (data.CURRENCY_CODE || '') : (selectedAccount ? selectedAccount.currency : null);

        return {
            type: 'UTILITY',
            extendedType: 'PAYMENT',
            provider: paymentConfig.provider,
            providerProduct: paymentConfig.providerProduct,
            beneficiaryAccount: identifierInput.val().trim(),
            beneficiaryName: data.BILL_DETAILS || '',
            amount: amount,
            currency: currency,
            sourceAccountId: selectedAccount ? selectedAccount.id : null
        };
    },

    getApprovalRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val(),
            status: 'APPROVED'
        };
    },

    isPaymentReady: () => {
        if (paymentConfig.amountLocked) {
            var accountSelected = fixedSourceAccountSelect && fixedSourceAccountSelect.getValue();
            return accountSelected && confirmationSwitch.is(':checked');
        }
        return areInputsValid([sourceAccountInput, identifierInput, amountInput, confirmationSwitch]);
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeComponents();
});
