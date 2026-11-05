let paymentForm, sourceAccountInput, msisdnInput, paymentAmountInput, viewTransactionBtn, paymentFinishBtn,
    paymentConfirmationSwitch;
let providerBadge, providerSpan, msisdnSpan, sourceAccountSpan, currencySpan, amountSpan, verificationCodeSpan;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput;
let twoStepCodeInput1, authCodeInput;
let authSpinnerText, paymentResponseMessageHeader, paymentReferenceHeader;
let authHeader, deliveryChannelSpan;
let buyForSelfSwitch, paymentAuthorizeBtn, paymentSummaryContinueBtn;
let productSelect;

const setup = {
    bindUI: () => {
        paymentForm = $('#paymentForm');
        sourceAccountInput = $('#paymentSourceAccount');
        msisdnInput = $('#msisdnInput');
        paymentAmountInput = $('#paymentAmount');
        paymentConfirmationSwitch = $('#paymentConfirmationSwitch');
        viewTransactionBtn = $('#viewTransactionBtn');
        paymentFinishBtn = $('#paymentFinishBtn');
        providerBadge = $('#providerBadge');
        providerSpan = $('#providerSpan');
        msisdnSpan = $('#msisdnSpan');
        sourceAccountSpan = $('#sourceAccountSpan');
        currencySpan = $('#currencySpan');
        amountSpan = $('#amountSpan');
        authHeader = $('#authHeader');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tranIdHiddenInput = $('#tranIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
        authSpinnerText = $('#authSpinnerText');
        paymentResponseMessageHeader = $('#paymentResponseMessageHeader');
        paymentReferenceHeader = $('#paymentReferenceHeader');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        buyForSelfSwitch = $('#buyForSelfSwitch');
        paymentAuthorizeBtn = $('#paymentAuthorizeBtn');
        paymentSummaryContinueBtn = $('#paymentSummaryContinueBtn');
        productSelect = $('#productSelect');
    },
    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select');
        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("paymentStepFormProgress").style.display = 'none';
                document.getElementById("paymentStepFormContent").style.display = 'none';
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
                authHeader.text("Processing Request");
                paymentConfirmationSwitch.prop('checked', false);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'paymentFinishFooter']);
                toggleElementsVisibility(['paymentFinishBtn', 'paymentDeferAuthBtn', 'paymentAuthorizeBtn', 'paymentAuthorizeDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("");
                helper.scrollToTop();
            }
        }));

        // Currency prefix on amount, derived from selected source account
        const paymentAmountCurrencyAddon = $('#paymentAmountCurrencyAddon');
        const updateAmountCurrency = function () {
            const account = helper.getSelectedAccount(sourceAccountInput.val());
            paymentAmountCurrencyAddon.text(account && account.currency ? account.currency : '—');
        };
        const sourceTomSelect = sourceAccountInput[0] && sourceAccountInput[0].tomselect;
        if (sourceTomSelect) sourceTomSelect.on('change', updateAmountCurrency);
        sourceAccountInput.on('change', updateAmountCurrency);

        paymentAmountInput.on('input', function () {
            let value = $(this).val();
            let regex = /^\d+(\.\d{0,2})?$/;
            let amount = parseFloat(value);
            let el = this;
            if (regex.test(value) && amount >= 0.50 && amount <= 500) {
                el.setCustomValidity('');
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                el.setCustomValidity('Please enter an amount between $0.50 and $500.00');
                $(this).removeClass('is-valid').addClass('is-invalid');
            }
        });

        msisdnInput.on('input', function () {
            helper.detectProvider();
        });

        // Buy for self/other toggle
        buyForSelfSwitch.on('change', function () {
            if ($(this).is(':checked')) {
                msisdnInput.val(helper.toLocalFormat(userMsisdn)).attr('readonly', true);
                msisdnInput.removeClass('is-invalid is-valid');
                helper.detectProvider();
                toggleElementVisibility('msisdnHelperText');
            } else {
                msisdnInput.val('').attr('readonly', false).removeClass('is-valid');
                toggleElementVisibility('providerBadge');
                toggleElementVisibility('msisdnHelperText', true);
                helper.toggleAmountMode(null);
                msisdnInput.focus();
            }
        });

        // Pre-fill with user's MSISDN on load
        if (userMsisdn) {
            msisdnInput.val(helper.toLocalFormat(userMsisdn)).attr('readonly', true);
            helper.detectProvider();
        }
    },
    onClickEvents: () => {
        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken(false);
        });

        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            events.resendAuthToken(true);
        });

        $(document).on('click', '.paymentDeferAuthBtn', function () {
            window.location.href = `/transactions/${tranIdHiddenInput.val()}`;
        });
    }
}

const events = {
    initiatePayment: () => {
        const paymentRequest = helper.getPaymentRequest();

        if (!isNullOrUndefined(paymentRequest)) {
            $.ajax({
                type: 'POST',
                url: '/api/client/transaction/initiate',
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(paymentRequest),
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        actionIdHiddenInput.val(response.actionId);
                        tranIdHiddenInput.val(response.resourceId);
                        tokenReferenceHiddenInput.val(response.reference);
                        viewTransactionBtn.attr('href', `/transactions/${response.resourceId}`);

                        toggleElementsVisibility(['paymentDeferAuthBtn', 'paymentAuthorizeBtn', 'paymentAuthorizeDiv'], true);
                        toggleElementsVisibility(['paymentFinishFooter'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');

                        if (response.twoFactorAuthEnabled) {
                            authHeader.text("2-Step Payment Authorization");
                            verificationCodeSpan.text(response.reference);
                            deliveryChannelSpan.text(response.deliveryChannel);
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                            twoStepCodeInput1.focus();
                        } else {
                            authHeader.text("Payment Authorization");
                            toggleElementsVisibility(['noAuthDisplayDiv'], true);
                        }
                    } else {
                        authHeader.text("Payment Initiated");
                        paymentFinishBtn.attr('href', `/transactions/${response.resourceId}`);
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
                    const message = getSafeErrorMessage(xhr, 'Failed to purchase airtime. Please try again.');
                    authSpinnerText.text(message);
                }
            });
        }
    },
    approvePayment: () => {
        const approveRequest = helper.getApprovalRequest();

        if (!isNullOrUndefined(approveRequest)) {
            disableFormSubmit(true, paymentAuthorizeBtn);
            $.ajax({
                type: 'POST',
                url: '/api/client/transaction/approve',
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(approveRequest),
                success: function (response) {
                    toggleElementVisibility('paymentProcessingDisplayDiv');
                    toggleElementVisibility('paymentResponseDisplayDiv', true);

                    if (isSuccessfulResponse(response)) {
                        paymentReferenceHeader.text(`Reference: ${response.reference}`);
                        paymentResponseMessageHeader.text("Your airtime purchase was successful!");
                        toggleElementsVisibility(['paymentReferenceHeader', 'paymentSuccessImageDiv'], true);
                        toggleElementVisibility('paymentErrorImageDiv');
                    } else if (isStillProcessingResponse(response)) {
                        // No answer from the provider yet, and the account may already be debited: buying again
                        // could pay twice. The outcome is settled on the transaction itself.
                        paymentReferenceHeader.text(`Reference: ${response.reference}`);
                        paymentResponseMessageHeader.text('Your purchase is being confirmed. Your account may already have '
                            + 'been debited, so do not buy again. The result will appear on the transaction.');
                        toggleElementVisibility('paymentReferenceHeader', true);
                        toggleElementVisibility('paymentErrorImageDiv');
                    } else {
                        paymentResponseMessageHeader.text(`Request failed: ${response.responseDescription}`);
                    }
                },
                error: function (xhr) {
                    toggleElementsVisibility(['paymentResponseDisplayDiv'], true);
                    toggleElementVisibility('paymentProcessingDisplayDiv');
                    // No answer is not a failed purchase: it may have gone through, so never invite a second one blind.
                    const message = getSafeErrorMessage(xhr, 'Payment approval failed. Check your transactions before buying again.');
                    paymentResponseMessageHeader.text(`Request failed: ${message}`);
                },
                complete: function () {
                    disableFormSubmit(false, paymentAuthorizeBtn);
                }
            });
        }
    },
    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/client/transaction/resendToken';

        if (useAlternateChannel) {
            URL = '/api/client/transaction/resendToken/alternateChannel';
        }

        const resendRequest = {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        };

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(resendRequest),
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
            complete: function () {
                toggleElementVisibility('authProcessingDisplayDiv');
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'paymentFinishFooter'], true);
                twoStepCodeInput1.focus();
            }
        });
    }
}

const helper = {
    populateSummary: () => {
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());
        const normalizedMsisdn = helper.normalizeMsisdn(msisdnInput.val());
        const provider = helper.resolveProvider(normalizedMsisdn);
        const selectedProduct = helper.getSelectedProduct();

        providerSpan.text(provider || 'Unknown');
        msisdnSpan.text(normalizedMsisdn);
        sourceAccountSpan.text(selectedAccount ? selectedAccount.mask : '');
        currencySpan.text(selectedAccount ? selectedAccount.currency : '');
        // currencySpan already shows the code — bare number avoids doubling a "$" onto it
        amountSpan.text(selectedProduct
            ? formatAmount((selectedProduct.price / 100).toFixed(2), '')
            : formatAmount(paymentAmountInput.val(), ''));
    },
    scrollToTop: (el = '.js-step-form') => {
        el = document.querySelector(el);
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        });
    },
    getSelectedAccount(accountId) {
        return accounts.find(function (item) {
            return item.id === accountId;
        });
    },
    getPaymentRequest: () => {
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());
        const selectedProduct = helper.getSelectedProduct();

        return {
            type: 'UTILITY',
            extendedType: 'PAYMENT',
            currency: selectedAccount ? selectedAccount.currency : null,
            providerProduct: selectedProduct ? selectedProduct.name : 'AIRTIME',
            beneficiaryAccount: helper.normalizeMsisdn(msisdnInput.val()),
            amount: selectedProduct ? (selectedProduct.price / 100).toFixed(2) : paymentAmountInput.val(),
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
        const selectedProduct = helper.getSelectedProduct();
        if (selectedProduct) {
            return areInputsValid([sourceAccountInput, msisdnInput, productSelect, paymentConfirmationSwitch]);
        }
        return areInputsValid([sourceAccountInput, msisdnInput, paymentAmountInput, paymentConfirmationSwitch]);
    },
    normalizeMsisdn: (msisdn) => {
        if (!msisdn) return '';
        msisdn = msisdn.trim();
        if (msisdn.startsWith('0')) {
            return '263' + msisdn.substring(1);
        }
        return msisdn;
    },
    toLocalFormat: (msisdn) => {
        if (!msisdn) return '';
        msisdn = msisdn.trim();
        if (msisdn.startsWith('263')) {
            return '0' + msisdn.substring(3);
        }
        return msisdn;
    },
    resolveProvider: (normalizedMsisdn) => {
        if (!normalizedMsisdn) return null;
        if (normalizedMsisdn.startsWith('26377') || normalizedMsisdn.startsWith('26378')) {
            return 'Econet';
        }
        if (normalizedMsisdn.startsWith('26371')) {
            return 'NetOne';
        }
        return null;
    },
    detectProvider: () => {
        const rawValue = msisdnInput.val();
        const normalizedMsisdn = helper.normalizeMsisdn(rawValue);
        const provider = helper.resolveProvider(normalizedMsisdn);
        const pattern = /^(0|263)(71|77|78)\d{7}$/;

        if (provider && pattern.test(rawValue)) {
            providerBadge.text(provider);
            manageElementClass(providerBadge, 'bg-soft-primary');
            manageElementClass(providerBadge, 'bg-soft-info');
            if (provider === 'Econet') {
                manageElementClass(providerBadge, 'bg-soft-primary', true);
            } else {
                manageElementClass(providerBadge, 'bg-soft-info', true);
            }
            toggleElementVisibility('providerBadge', true);
            msisdnInput.removeClass('is-invalid').addClass('is-valid');
            helper.toggleAmountMode(provider);
        } else if (rawValue.length > 0) {
            toggleElementVisibility('providerBadge');
            msisdnInput.removeClass('is-valid').addClass('is-invalid');
            helper.toggleAmountMode(null);
        } else {
            toggleElementVisibility('providerBadge');
            msisdnInput.removeClass('is-invalid is-valid');
            helper.toggleAmountMode(null);
        }
    },
    hasProductsForProvider: (provider) => {
        return productSelect.find('option[data-provider="' + provider + '"]').length > 0;
    },
    toggleAmountMode: (provider) => {
        if (provider && helper.hasProductsForProvider(provider)) {
            // Provider has fixed products — show dropdown, hide free-text amount
            toggleElementVisibility('paymentAmountDiv');
            toggleElementVisibility('productSelectionDiv', true);
            paymentAmountInput.removeAttr('required');
            productSelect.attr('required', 'required');

            // Reset TomSelect value
            var instance = productSelect[0].tomselect;
            if (instance) instance.setValue('', true);
        } else {
            // Free-text amount mode
            toggleElementVisibility('paymentAmountDiv', true);
            toggleElementVisibility('productSelectionDiv');
            paymentAmountInput.attr('required', 'required');
            productSelect.removeAttr('required');

            var instance = productSelect[0].tomselect;
            if (instance) instance.setValue('', true);
        }
    },
    getSelectedProduct: () => {
        const selectedName = productSelect.val();
        if (!selectedName) return null;

        const selectedOption = productSelect.find('option[value="' + selectedName + '"]');
        if (selectedOption.length === 0) return null;

        return {
            name: selectedName,
            displayName: selectedOption.text(),
            price: parseInt(selectedOption.data('price'))
        };
    }
}

$(document).on('ready', function () {
    setup.bindUI();
    setup.initializeComponents();
    setup.onClickEvents();
    // Wire the six 2FA digit boxes to #authCodeInput; without this an airtime
    // purchase that requires 2FA submits an empty token and approval fails.
    initializeOtpEvents();
});
