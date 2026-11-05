/**
 * Generic Utility Payment — config-driven from paymentConfig object.
 * Supports two flows:
 *   1. Free-amount (amountLocked=false): Source Account → Identifier → Amount → Summary (+ inquiry) → Auth
 *   2. Fixed-amount (amountLocked=true):  Identifier → Summary (+ inquiry: amount, name, source filter) → Auth
 *
 * Inquiry runs on step 2 entry. Continue button + confirmation switch only show on inquiry success.
 * On failure, alert appears at top of summary card (transfer-style).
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

let sourceAccountInput, identifierInput, amountInput;
let fixedSourceAccountSelect;
let confirmationSwitch;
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
        confirmationSwitch = $('#confirmationSwitch');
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

        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("utilityStepFormProgress").style.display = 'none';
                document.getElementById("utilityStepFormContent").style.display = 'none';
                document.getElementById("paymentStepSuccessMessage").style.display = 'block';
                events.approvePayment();
            },
            onNextStep: function () {
                if (helper.isPaymentReady()) {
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

                // Reset summary state on going back
                toggleElementsVisibility(['inquiryProcessingDiv', 'inquiryAlertDiv', 'summaryContinueBtn', 'confirmationSwitchDiv', 'fixedSourceAccountDiv']);

                helper.scrollToTop();
            }
        }));

        // OTP box wiring is handled by the shared initializeOtpEvents() (see $(document).ready).
        // The old bespoke handler here dumped an SMS-autofilled 6-digit code into box 1 on mobile
        // (no multi-char split); the shared helper splits a pasted/autofilled code across all boxes.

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
    verifyIdentifier: () => {
        var identifier = identifierInput.val().trim();
        if (!identifier) return;

        // Customs: normalize to uppercase (format already validated inline via pattern attribute)
        if (paymentConfig.providerProduct === 'CUSTOMS_DUTY') {
            identifier = identifier.toUpperCase();
            identifierInput.val(identifier);
            $('#summaryIdentifier').text(identifier);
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
                    inquiryResponse = response;
                    helper.applyInquiryResponse();
                } else {
                    $('#inquiryAlertHeader').text('Verification Failed');
                    $('#inquiryAlertText').text(response.responseDescription || 'Inquiry failed');
                    toggleElementVisibility('inquiryAlertDiv', true);
                }
            },
            error: function (xhr) {
                var message = getSafeErrorMessage(xhr, 'Verification failed. Please try again later.');
                $('#inquiryAlertHeader').text('Verification Failed');
                $('#inquiryAlertText').text(message);
                toggleElementVisibility('inquiryAlertDiv', true);
            },
            complete: function () {
                toggleElementVisibility('inquiryProcessingDiv');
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
                } else if (isStillProcessingResponse(response)) {
                    // The provider has not confirmed it yet, and the account may already be debited: paying again
                    // could pay twice. The outcome is settled on the transaction itself.
                    paymentReferenceHeader.text('Reference: ' + response.reference);
                    paymentResponseMessageHeader.text('Your payment is being confirmed. Your account may already have '
                        + 'been debited, so do not pay again. The result will appear on the transaction.');
                    toggleElementVisibility('paymentReferenceHeader', true);
                    toggleElementVisibility('paymentErrorImageDiv');
                } else {
                    paymentResponseMessageHeader.text('Request failed: ' + response.responseDescription);
                }
            },
            error: function (xhr) {
                toggleElementVisibility('paymentProcessingDisplayDiv');
                toggleElementVisibility('paymentResponseDisplayDiv', true);
                // No answer is not a failed payment: it may have gone through, so never invite a second one blind.
                var message = getSafeErrorMessage(xhr, 'Payment approval failed. Check your transactions before paying again.');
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
        // User-entered fields populate immediately
        $('#summaryIdentifier').text(identifierInput.val().trim());

        if (!paymentConfig.amountLocked) {
            var selectedAccount = helper.getSelectedAccount();
            $('#summarySourceAccount').text(selectedAccount ? selectedAccount.mask : '');
            $('#summaryCurrency').text(selectedAccount ? selectedAccount.currency : '');
            $('#summaryAmount').text(formatAmount(amountInput.val()));
        } else {
            // Reset inquiry-derived fields while inquiry is in flight
            $('#summaryCurrency').text('');
            $('#summaryAmount').text('- - -');
        }
        $('#summaryTaxpayerName').text('- - -');

        // Reset visibility — alert/buttons will show on inquiry result
        toggleElementsVisibility(['inquiryAlertDiv', 'summaryContinueBtn', 'confirmationSwitchDiv']);

        if (!inquiryResponse) {
            toggleElementVisibility('inquiryProcessingDiv', true);
            events.verifyIdentifier();
        } else {
            helper.applyInquiryResponse();
        }
    },

    applyInquiryResponse: () => {
        var data = inquiryResponse ? (inquiryResponse.additionalData || {}) : {};
        $('#summaryTaxpayerName').text(data.BILL_DETAILS || '- - -');

        if (paymentConfig.amountLocked) {
            $('#summaryCurrency').text(data.CURRENCY_CODE || '');
            $('#summaryAmount').text(formatAmount(data.BILL_AMOUNT || '0'));
            helper.filterAccountsByCurrency(data.CURRENCY_CODE || '');
            toggleElementVisibility('fixedSourceAccountDiv', true);
        }

        toggleElementVisibility('inquiryAlertDiv');
        toggleElementsVisibility(['summaryContinueBtn', 'confirmationSwitchDiv'], true);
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
    // Shared OTP handling: fills all six boxes from an SMS autofill/paste and keeps the hidden
    // #authCodeInput in sync (standard fragment ids). Replaces the removed bespoke .code-input handler.
    initializeOtpEvents('#otp-input', '#authCodeInput', 'authSpinnerText');
    setup.initializeComponents();
});
