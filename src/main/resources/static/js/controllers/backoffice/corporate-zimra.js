/**
 * Corporate Client ZIMRA Tab
 *
 * Default view: TIN + taxpayer + registered accounts (server-rendered) or empty state
 * Registration: HSStepForm 3-step:
 *   Step 1: Enter TIN → verify with ZIMRA
 *   Step 2: Verified details + select accounts (pre-populated from model)
 *   Step 3: Registration result (processing → success/failure)
 */

let regTinInput, regVerifyBtn, regCancelBtn;
let regAccountsSelect = null;
let verifiedTin = null;
let verifiedTaxpayerName = null;

const setup = {
    bindUI: () => {
        regTinInput = $('#regTinInput');
        regVerifyBtn = $('#regVerifyBtn');
        regCancelBtn = $('#regCancelBtn');
    },

    attachListeners: () => {
        $('#startRegistrationBtn').on('click', events.showRegistrationForm);
        $('#registerMoreBtn').on('click', events.showRegistrationForm);
        $('.register-more-trigger').on('click', events.showRegistrationForm);
        regCancelBtn.on('click', events.hideRegistrationForm);
        $('#regSubmitBtn').on('click', events.registerAccounts);
    }
};

const events = {
    showRegistrationForm: () => {
        toggleElementVisibility('defaultView');
        toggleElementVisibility('registrationView', true);

        if (clientTin) {
            regTinInput.val(clientTin);
        }

        // Reset form to step 1 so user always starts fresh
        verifiedTin = null;
        verifiedTaxpayerName = null;
        $('#regTinStep').addClass('active').show();
        $('#regSelectStep').removeClass('active').hide();
        $('#regResultStep').removeClass('active').hide();
        toggleElementVisibility('regProcessingDiv', true);
        toggleElementVisibility('regVerifiedDiv');
        toggleElementVisibility('regErrorDiv');
        toggleElementVisibility('regStep2Footer');
        toggleElementVisibility('regContinueToStep3Div');
        $('#regStepFormProgress').children().removeClass('is-valid is-invalid active focus');
        $('#regStepFormProgress').children().first().addClass('active focus');

        // Init TomSelect on the server-rendered options
        if (!regAccountsSelect) {
            regAccountsSelect = new TomSelect('#regAccountsSelect', {
                placeholder: 'Select accounts to register with ZIMRA...',
                plugins: ['remove_button'],
                onItemAdd: function () { helpers.enforceOnePerCurrency(); },
                onItemRemove: function () { helpers.enforceOnePerCurrency(); }
            });
        }

        HSBsDropdown.init();

        new HSStepForm('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            onNextStep: function () {
                if (!verifiedTin) {
                    // Step 1 → 2: verify TIN with ZIMRA
                    events.verifyTin();
                } else {
                    // Step 2 → 3: register accounts
                    events.registerAccounts();
                }
            },
            onPrevStep: function () {
                toggleElementVisibility('regProcessingDiv', true);
                toggleElementVisibility('regVerifiedDiv');
                toggleElementVisibility('regErrorDiv');
                toggleElementVisibility('regStep2Footer');
                toggleElementVisibility('regContinueToStep3Div');
                verifiedTin = null;
                verifiedTaxpayerName = null;
            }
        });
    },

    hideRegistrationForm: () => {
        toggleElementVisibility('registrationView');
        toggleElementVisibility('defaultView', true);
        verifiedTin = null;
        verifiedTaxpayerName = null;
    },

    verifyTin: () => {
        var tin = regTinInput.val().trim();

        toggleElementVisibility('regProcessingDiv', true);
        toggleElementVisibility('regVerifiedDiv');
        toggleElementVisibility('regErrorDiv');
        toggleElementVisibility('regStep2Footer');
        toggleElementVisibility('regContinueToStep3Div');

        $.ajax({
            type: 'POST',
            url: '/api/back-office/utility/inquiry',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                provider: 'ZIMRA',
                destinationAccount: tin
            }),
            success: function (response) {
                toggleElementVisibility('regProcessingDiv');

                if (response.responseCode === '000') {
                    var data = response.additionalData || {};
                    verifiedTin = tin;
                    verifiedTaxpayerName = data.BILL_DETAILS || '';

                    $('#regVerifiedTin').text(tin);
                    $('#regVerifiedName').text(verifiedTaxpayerName || 'N/A');
                    $('#regStep3TaxpayerName').text(verifiedTaxpayerName || 'N/A');
                    $('#regStep3Tin').text(tin);

                    toggleElementVisibility('regVerifiedDiv', true);
                    toggleElementVisibility('regContinueToStep3Div', true);
                } else {
                    var now = moment().format("DD MMM YYYY HH:mm");
                    var reference = response.reference || response.upstreamReference || '';

                    $('#regErrorTin').text(tin);
                    $('#regErrorTimestamp').text(now);
                    $('#regErrorMessage').text(response.responseDescription || 'TIN verification failed');

                    if (reference) {
                        $('#regErrorReference').text(reference);
                        toggleElementVisibility('regErrorReferenceRow', true);
                    } else {
                        toggleElementVisibility('regErrorReferenceRow');
                    }

                    toggleElementVisibility('regErrorDiv', true);
                }

                toggleElementVisibility('regStep2Footer', true);
            },
            error: function (xhr) {
                toggleElementVisibility('regProcessingDiv');
                var message = getSafeErrorMessage(xhr, 'Failed to verify TIN');
                displayToaster('Error', message, 'error');
                toggleElementVisibility('regStep2Footer', true);
            }
        });
    },

    registerAccounts: () => {
        var selectedValues = regAccountsSelect ? regAccountsSelect.getValue() : [];
        var selectedAccountIds = selectedValues;

        toggleElementVisibility('regSubmitProcessingDiv', true);
        toggleElementVisibility('regResultSuccessDiv');
        toggleElementVisibility('regResultErrorDiv');
        toggleElementVisibility('regStep3Footer');

        $.ajax({
            type: 'POST',
            url: '/api/back-office/utility/register',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                provider: 'ZIMRA',
                providerProduct: 'DOMESTIC_TAX',
                destinationAccount: verifiedTin,
                participantId: clientId,
                accountIds: selectedAccountIds
            }),
            success: function (response) {
                toggleElementVisibility('regSubmitProcessingDiv');

                if (response.responseCode === '000') {
                    toggleElementVisibility('regResultSuccessDiv', true);
                    reloadPage();
                } else {
                    var message = response.responseDescription || 'Registration failed';
                    $('#regResultErrorMessage').text(message);
                    toggleElementVisibility('regResultErrorDiv', true);
                    toggleElementVisibility('regStep3Footer', true);
                }
            },
            error: function (xhr) {
                toggleElementVisibility('regSubmitProcessingDiv');
                var message = getSafeErrorMessage(xhr, 'Failed to register accounts');
                displayToaster('Error', message, 'error');
                toggleElementVisibility('regStep3Footer', true);
            }
        });
    }
};

const helpers = {
    enforceOnePerCurrency: () => {
        if (!regAccountsSelect) return;

        var selectedValues = regAccountsSelect.getValue();

        // Get currencies of selected accounts from the original <option> data-currency attributes
        var takenCurrencies = [];
        selectedValues.forEach(function (id) {
            var optionEl = document.querySelector('#regAccountsSelect option[value="' + id + '"]');
            if (optionEl && optionEl.dataset.currency) {
                takenCurrencies.push(optionEl.dataset.currency);
            }
        });

        Object.keys(regAccountsSelect.options).forEach(function (key) {
            var opt = regAccountsSelect.options[key];
            var optionEl = document.querySelector('#regAccountsSelect option[value="' + key + '"]');
            var currency = optionEl ? optionEl.dataset.currency || '' : '';
            var isSelected = selectedValues.indexOf(key) !== -1;
            var currencyTaken = takenCurrencies.indexOf(currency) !== -1;

            if (currencyTaken && !isSelected) {
                regAccountsSelect.updateOption(key, { value: key, text: opt.text, disabled: true });
            } else {
                regAccountsSelect.updateOption(key, { value: key, text: opt.text, disabled: false });
            }
        });

        regAccountsSelect.refreshOptions(false);
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.attachListeners();
});
