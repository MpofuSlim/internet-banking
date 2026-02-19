let invoiceForm, invoiceNumberInput, amountInput, settlementAccountInput, currencyInput, currencyDisplay;
let issueDateInput, dueDateInput, anchorInput, narrationInput;
let issuerNameInput, issuerRegInput, issuerEmailInput, issuerPhoneInput, issuerAddressInput;
let anchorDetailsDiv, anchorNameDisplay, anchorRegDisplay, anchorAddressDisplay, anchorEmailDisplay;
let summaryInvoiceNumber, summaryAmount, summaryCurrency, summarySettlementAccount;
let summaryIssueDate, summaryDueDate, summaryAnchorName, summaryIssuerName;
let summaryNarration, summaryNarrationRow;
let pricingTenor, pricingDiscountRate, pricingDiscountAmount, pricingFeeAmount, pricingNetAmount;
let confirmationSwitch, summaryContinueBtn;
let authHeader, authSpinnerDiv, authSpinnerText, authProcessingDisplayDiv;
let authReferenceDisplayDiv, authInputDisplayDiv, noAuthDisplayDiv;
let deliveryChannelSpan, verificationCodeSpan, authCodeInput;
let actionIdHiddenInput, invoiceIdHiddenInput, tokenReferenceHiddenInput;
let invoiceFinishFooter, viewInvoiceBtn, deferAuthBtn, invoiceAuthorizeDiv, invoiceAuthorizeBtn;
let invoiceProcessingDisplayDiv, invoiceResponseDisplayDiv;
let invoiceSuccessImageDiv, invoiceErrorImageDiv, invoiceResponseMessageHeader, viewInvoiceResultBtn;

let anchors = [];
let readyToInitiate = false;

const setup = {
    bindUI: () => {
        invoiceForm = $('#invoiceForm');
        invoiceNumberInput = $('#invoiceNumberInput');
        amountInput = $('#amountInput');
        settlementAccountInput = $('#settlementAccountInput');
        currencyInput = $('#currencyInput');
        currencyDisplay = $('#currencyDisplay');
        issueDateInput = $('#issueDateInput');
        dueDateInput = $('#dueDateInput');
        anchorInput = $('#anchorInput');
        narrationInput = $('#narrationInput');
        issuerNameInput = $('#issuerNameInput');
        issuerRegInput = $('#issuerRegInput');
        issuerEmailInput = $('#issuerEmailInput');
        issuerPhoneInput = $('#issuerPhoneInput');
        issuerAddressInput = $('#issuerAddressInput');
        anchorDetailsDiv = $('#anchorDetailsDiv');
        anchorNameDisplay = $('#anchorNameDisplay');
        anchorRegDisplay = $('#anchorRegDisplay');
        anchorAddressDisplay = $('#anchorAddressDisplay');
        anchorEmailDisplay = $('#anchorEmailDisplay');
        summaryInvoiceNumber = $('#summaryInvoiceNumber');
        summaryAmount = $('#summaryAmount');
        summaryCurrency = $('#summaryCurrency');
        summarySettlementAccount = $('#summarySettlementAccount');
        summaryIssueDate = $('#summaryIssueDate');
        summaryDueDate = $('#summaryDueDate');
        summaryAnchorName = $('#summaryAnchorName');
        summaryIssuerName = $('#summaryIssuerName');
        summaryNarration = $('#summaryNarration');
        summaryNarrationRow = $('#summaryNarrationRow');
        pricingTenor = $('#pricingTenor');
        pricingDiscountRate = $('#pricingDiscountRate');
        pricingDiscountAmount = $('#pricingDiscountAmount');
        pricingFeeAmount = $('#pricingFeeAmount');
        pricingNetAmount = $('#pricingNetAmount');
        confirmationSwitch = $('#confirmationSwitch');
        summaryContinueBtn = $('#summaryContinueBtn');
        authHeader = $('#authHeader');
        authSpinnerDiv = $('#authSpinnerDiv');
        authSpinnerText = $('#authSpinnerText');
        authProcessingDisplayDiv = $('#authProcessingDisplayDiv');
        authReferenceDisplayDiv = $('#authReferenceDisplayDiv');
        authInputDisplayDiv = $('#authInputDisplayDiv');
        noAuthDisplayDiv = $('#noAuthDisplayDiv');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        authCodeInput = $('#authCodeInput');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        invoiceIdHiddenInput = $('#invoiceIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        invoiceFinishFooter = $('#invoiceFinishFooter');
        viewInvoiceBtn = $('#viewInvoiceBtn');
        deferAuthBtn = $('#deferAuthBtn');
        invoiceAuthorizeDiv = $('#invoiceAuthorizeDiv');
        invoiceAuthorizeBtn = $('#invoiceAuthorizeBtn');
        invoiceProcessingDisplayDiv = $('#invoiceProcessingDisplayDiv');
        invoiceResponseDisplayDiv = $('#invoiceResponseDisplayDiv');
        invoiceSuccessImageDiv = $('#invoiceSuccessImageDiv');
        invoiceErrorImageDiv = $('#invoiceErrorImageDiv');
        invoiceResponseMessageHeader = $('#invoiceResponseMessageHeader');
        viewInvoiceResultBtn = $('#viewInvoiceResultBtn');
    },
    bindEvents: () => {
        // Settlement account change → update currency
        settlementAccountInput.on('change', function () {
            var selected = $(this).find(':selected');
            var currency = selected.data('currency') || '';
            currencyInput.val(currency);
            currencyDisplay.val(currency || 'Select a settlement account first');
        });

        // Anchor selection → show details
        anchorInput.on('change', function () {
            var anchorId = $(this).val();
            helper.showAnchorDetails(anchorId);
        });

        // Amount validation
        amountInput.on('input', function () {
            var value = $(this).val();
            var regex = /^\d+(\.\d{0,2})?$/;
            if (regex.test(value)) {
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                $(this).removeClass('is-valid').addClass('is-invalid');
            }
        });

        // Resend token buttons
        $('.resendTokenBtn').click(function () {
            events.resendToken(false);
        });

        $('.resendTokenAlternateChannelBtn').click(function () {
            events.resendToken(true);
        });

        // Defer authorization
        deferAuthBtn.click(function () {
            displayToaster('Invoice Submitted', 'Invoice submitted. You can authorize it later.', 'success');
            setTimeout(function () {
                window.location.href = '/invoice-discounting/' + invoiceIdHiddenInput.val();
            }, 1500);
        });
    },
    loadAnchors: () => {
        $.ajax({
            type: "GET",
            url: "/api/client/invoice-discounting/anchors",
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    anchors = response;
                    var tomSelectInstance = anchorInput[0] ? anchorInput[0].tomselect : null;
                    if (tomSelectInstance) {
                        response.forEach(function (anchor) {
                            tomSelectInstance.addOption({
                                value: anchor.id,
                                text: anchor.name + (anchor.registrationNumber ? ' (' + anchor.registrationNumber + ')' : '')
                            });
                        });
                        tomSelectInstance.refreshOptions(false);
                    }
                }
            },
            error: function (xhr) {
                displayToaster('Error', getSafeErrorMessage(xhr, 'Failed to load anchors'), 'error');
            }
        });
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');
    },
    initializeStepForm: () => {
        new HSStepForm('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("invoiceStepFormProgress").style.display = 'none';
                document.getElementById("invoiceStepFormContent").style.display = 'none';
                document.getElementById("invoiceStepSuccessMessage").style.display = 'block';
                events.approveInvoice();
            },
            onNextStep: function () {
                if (readyToInitiate) {
                    events.initiateInvoice();
                } else {
                    helper.populateSummary();
                }
                helper.scrollToTop();
            },
            onPrevStep: function () {
                // Reset authorization step state
                authHeader.text("Processing Request");
                confirmationSwitch.prop('checked', false);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'invoiceFinishFooter'], false);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                manageElementClass(authSpinnerText, 'text-danger');
                manageElementClass(authSpinnerText, 'text-primary', true);
                authSpinnerText.text('');
                readyToInitiate = false;
            }
        });
    }
}

const events = {
    initiateInvoice: () => {
        const invoiceRequest = helper.getInvoiceRequest();

        $.ajax({
            type: 'POST',
            url: '/api/client/invoice-discounting/initiate',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(invoiceRequest),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    actionIdHiddenInput.val(response.actionId);
                    invoiceIdHiddenInput.val(response.resourceId);
                    tokenReferenceHiddenInput.val(response.reference);
                    viewInvoiceBtn.attr('href', '/invoice-discounting/' + response.resourceId);
                    viewInvoiceResultBtn.attr('href', '/invoice-discounting/' + response.resourceId);

                    toggleElementsVisibility(['deferAuthBtn', 'invoiceAuthorizeBtn', 'invoiceAuthorizeDiv'], true);
                    toggleElementsVisibility(['invoiceFinishFooter'], true);
                    toggleElementVisibility('authProcessingDisplayDiv');

                    if (response.twoFactorAuthEnabled) {
                        authHeader.text("2-Step Authorization");
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        $('#twoStepCodeInput1').focus();
                    } else {
                        authHeader.text("Invoice Authorization");
                        toggleElementsVisibility(['noAuthDisplayDiv'], true);
                    }
                } else {
                    authHeader.text("Failed to submit invoice");
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    authSpinnerText.text(response.responseDescription || 'Submission failed');
                }
            },
            error: function (xhr) {
                authHeader.text("Failed to submit invoice");
                toggleElementVisibility('authSpinnerDiv');
                manageElementClass(authSpinnerText, 'text-primary');
                manageElementClass(authSpinnerText, 'text-danger', true);
                var message = getSafeErrorMessage(xhr, 'Failed to submit invoice. Please try again.');
                authSpinnerText.text(message);
            }
        });
    },

    approveInvoice: () => {
        var authCode = authCodeInput.val();

        $.ajax({
            type: 'POST',
            url: '/api/client/invoice-discounting/approve',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify({
                resourceId: invoiceIdHiddenInput.val(),
                actionId: actionIdHiddenInput.val(),
                token: authCode,
                reference: tokenReferenceHiddenInput.val()
            }),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    invoiceResponseMessageHeader.text("Your invoice has been submitted successfully!");
                    toggleElementsVisibility(['invoiceResponseDisplayDiv', 'invoiceSuccessImageDiv'], true);
                    toggleElementsVisibility(['invoiceProcessingDisplayDiv', 'invoiceErrorImageDiv']);
                } else {
                    invoiceResponseMessageHeader.text('Request failed: ' + (response.responseDescription || 'Unknown error'));
                    toggleElementVisibility('invoiceResponseDisplayDiv', true);
                    toggleElementVisibility('invoiceProcessingDisplayDiv');
                }
            },
            error: function (xhr) {
                toggleElementsVisibility(['invoiceResponseDisplayDiv'], true);
                toggleElementVisibility('invoiceProcessingDisplayDiv');
                var message = getSafeErrorMessage(xhr, 'Invoice approval failed. Please try again.');
                invoiceResponseMessageHeader.text('Request failed: ' + message);
            }
        });
    },

    resendToken: (useAlternateChannel) => {
        var url = useAlternateChannel
            ? '/api/client/invoice-discounting/resendToken/alternateChannel'
            : '/api/client/invoice-discounting/resendToken';

        $.ajax({
            url: url,
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: actionIdHiddenInput.val(),
                tokenReference: tokenReferenceHiddenInput.val()
            }),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    tokenReferenceHiddenInput.val(response.tokenReference);
                    verificationCodeSpan.text(response.tokenReference);
                    deliveryChannelSpan.text(response.deliveryChannel || 'email');
                    displayToaster('Code Sent', 'A new verification code has been sent', 'success');
                } else {
                    displayToaster('Error', response.responseDescription || 'Failed to resend code', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Error', getSafeErrorMessage(xhr, 'Failed to resend code'), 'error');
            }
        });
    }
}

const helper = {
    getInvoiceRequest: () => {
        return {
            invoiceNumber: invoiceNumberInput.val(),
            amount: amountInput.val(),
            currency: currencyInput.val(),
            settlementAccount: settlementAccountInput.val(),
            issueDate: issueDateInput.val(),
            dueDate: dueDateInput.val(),
            anchorId: anchorInput.val(),
            issuerName: issuerNameInput.val(),
            issuerRegistrationNumber: issuerRegInput.val(),
            issuerContactEmail: issuerEmailInput.val(),
            issuerContactPhone: issuerPhoneInput.val(),
            issuerAddress: issuerAddressInput.val(),
            narration: narrationInput.val()
        };
    },

    populateSummary: () => {
        summaryInvoiceNumber.text(invoiceNumberInput.val());
        summaryAmount.text(formatAmount(amountInput.val()));
        summaryCurrency.text(currencyInput.val());
        summarySettlementAccount.text(settlementAccountInput.val());
        summaryIssueDate.text(moment(issueDateInput.val()).format("DD MMM YYYY"));
        summaryDueDate.text(moment(dueDateInput.val()).format("DD MMM YYYY"));

        // Anchor name
        var selectedAnchor = anchors.find(a => a.id === anchorInput.val());
        summaryAnchorName.text(selectedAnchor ? selectedAnchor.name : anchorInput.val());

        summaryIssuerName.text(issuerNameInput.val());

        // Narration
        var narration = narrationInput.val();
        if (narration && narration.trim() !== '') {
            summaryNarration.text(narration);
            toggleElementVisibility('summaryNarrationRow', true);
        } else {
            toggleElementVisibility('summaryNarrationRow', false);
        }

        // Indicative pricing
        helper.calculateIndicativePricing();

        // Mark that the next "Continue" should trigger initiation
        readyToInitiate = true;
    },

    calculateIndicativePricing: () => {
        var amount = parseFloat(amountInput.val()) || 0;
        var dueDate = dueDateInput.val();
        var today = new Date();
        var due = new Date(dueDate);
        var tenorDays = Math.ceil((due - today) / (1000 * 60 * 60 * 24));

        if (tenorDays < 1) tenorDays = 0;

        // Indicative rates from server config (replaced with Seven Labs in Phase 6)
        var discountRate = (typeof defaultDiscountRate !== 'undefined' && defaultDiscountRate) ? defaultDiscountRate : 12.0;
        var feeRate = (typeof defaultFeeRate !== 'undefined' && defaultFeeRate) ? defaultFeeRate : 1.5;

        var discountAmount = (amount * discountRate / 100) * (tenorDays / 365);
        var feeAmount = amount * feeRate / 100;
        var netAmount = amount - discountAmount - feeAmount;

        var currency = currencyInput.val() || '';

        pricingTenor.text(tenorDays + ' days');
        pricingDiscountRate.text(discountRate.toFixed(2) + '% p.a.');
        pricingDiscountAmount.text(formatAmount(discountAmount, currency + ' '));
        pricingFeeAmount.text(formatAmount(feeAmount, currency + ' '));
        pricingNetAmount.text(formatAmount(netAmount, currency + ' '));
    },

    showAnchorDetails: (anchorId) => {
        if (!anchorId) {
            toggleElementVisibility('anchorDetailsDiv', false);
            return;
        }

        var anchor = anchors.find(a => a.id === anchorId);
        if (anchor) {
            anchorNameDisplay.text(anchor.name);
            anchorRegDisplay.text(anchor.registrationNumber ? 'Reg: ' + anchor.registrationNumber : '');
            anchorAddressDisplay.text(anchor.address || '');
            anchorEmailDisplay.text(anchor.contactEmail || '');
            toggleElementVisibility('anchorDetailsDiv', true);
        } else {
            toggleElementVisibility('anchorDetailsDiv', false);
        }
    },

    updateAuthCode: () => {
        var code = '';
        $('.code-input').each(function () {
            code += $(this).val();
        });
        authCodeInput.val(code);

        if (code.length === 6) {
            invoiceAuthorizeBtn.prop('disabled', false);
        }
    },

    scrollToTop: (el) => {
        el = el || '.js-step-form';
        el = document.querySelector(el);
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.initializeComponents();
    setup.bindEvents();
    setup.loadAnchors();
    setup.initializeStepForm();
    initializeCsrf();
    initializeOtpEvents();
});
