let standingOrderForm;
let soSourceAccount, soAmount, soAmountCurrencyAddon;
let soBeneficiaryType, soBeneficiaryBank, soBeneficiaryBankDiv;
let soBeneficiaryAccount, soBeneficiaryName, soBeneficiaryNameDiv, soBeneficiaryNameHidden;
let soStartDate, soEndCondition, soTotalOccurrences, soTotalOccurrencesDiv, soEndDate, soEndDateDiv;
let soNarration, soRequireAuthPerExecutionSwitch, soBeneficiaryDetailsOnStatementSwitch;
let soConfirmationSwitch;

let soSourceAccountSpan, soBeneficiaryTypeSpan, soBeneficiaryBankSpan, soBeneficiaryBankSpanDiv;
let soBeneficiaryAccountSpan, soBeneficiaryNameSpan;
let soStartDateSpan, soEndConditionLabelSpan, soEndConditionValueSpan;
let soNarrationSpan, soNarrationSpanDiv;
let soRequireAuthPerExecutionSpan, soBeneficiaryDetailsOnStatementSpan;
let soCurrencySpan, soAmountSpan;

let soAlertHeader, soAlertText;
let soAuthHeader, soAuthSpinnerText, soVerificationCodeSpan, soDeliveryChannelSpan;
let soActionIdHiddenInput, soResourceIdHiddenInput, soTokenReferenceHiddenInput;
let soCodeInput1, soAuthCodeInput;
let standingOrderFinishBtn, soViewStandingOrderBtn;
let soFinalResponseHeader, soFinalReferenceHeader;

const setup = {
    bindUI: () => {
        standingOrderForm = $('#standingOrderForm');
        soSourceAccount = $('#soSourceAccount');
        soAmount = $('#soAmount');
        soAmountCurrencyAddon = $('#soAmountCurrencyAddon');
        soBeneficiaryType = $('#soBeneficiaryType');
        soBeneficiaryBank = $('#soBeneficiaryBank');
        soBeneficiaryBankDiv = $('#soBeneficiaryBankDiv');
        soBeneficiaryAccount = $('#soBeneficiaryAccount');
        soBeneficiaryName = $('#soBeneficiaryName');
        soBeneficiaryNameDiv = $('#soBeneficiaryNameDiv');
        soBeneficiaryNameHidden = $('#soBeneficiaryNameHidden');
        soStartDate = $('#soStartDate');
        soEndCondition = $('#soEndCondition');
        soTotalOccurrences = $('#soTotalOccurrences');
        soTotalOccurrencesDiv = $('#soTotalOccurrencesDiv');
        soEndDate = $('#soEndDate');
        soEndDateDiv = $('#soEndDateDiv');
        soNarration = $('#soNarration');
        soRequireAuthPerExecutionSwitch = $('#soRequireAuthPerExecutionSwitch');
        soBeneficiaryDetailsOnStatementSwitch = $('#soBeneficiaryDetailsOnStatementSwitch');
        soConfirmationSwitch = $('#soConfirmationSwitch');

        soSourceAccountSpan = $('#soSourceAccountSpan');
        soBeneficiaryTypeSpan = $('#soBeneficiaryTypeSpan');
        soBeneficiaryBankSpan = $('#soBeneficiaryBankSpan');
        soBeneficiaryBankSpanDiv = $('#soBeneficiaryBankSpanDiv');
        soBeneficiaryAccountSpan = $('#soBeneficiaryAccountSpan');
        soBeneficiaryNameSpan = $('#soBeneficiaryNameSpan');
        soStartDateSpan = $('#soStartDateSpan');
        soEndConditionLabelSpan = $('#soEndConditionLabelSpan');
        soEndConditionValueSpan = $('#soEndConditionValueSpan');
        soNarrationSpan = $('#soNarrationSpan');
        soNarrationSpanDiv = $('#soNarrationSpanDiv');
        soRequireAuthPerExecutionSpan = $('#soRequireAuthPerExecutionSpan');
        soBeneficiaryDetailsOnStatementSpan = $('#soBeneficiaryDetailsOnStatementSpan');
        soCurrencySpan = $('#soCurrencySpan');
        soAmountSpan = $('#soAmountSpan');

        soAlertHeader = $('#soAlertHeader');
        soAlertText = $('#soAlertText');
        soAuthHeader = $('#soAuthHeader');
        soAuthSpinnerText = $('#soAuthSpinnerText');
        soVerificationCodeSpan = $('#soVerificationCodeSpan');
        soDeliveryChannelSpan = $('#soDeliveryChannelSpan');
        soActionIdHiddenInput = $('#soActionIdHiddenInput');
        soResourceIdHiddenInput = $('#soResourceIdHiddenInput');
        soTokenReferenceHiddenInput = $('#soTokenReferenceHiddenInput');
        soCodeInput1 = $('#soCodeInput1');
        soAuthCodeInput = $('#soAuthCodeInput');
        standingOrderFinishBtn = $('#standingOrderFinishBtn');
        soViewStandingOrderBtn = $('#soViewStandingOrderBtn');
        soFinalResponseHeader = $('#soFinalResponseHeader');
        soFinalReferenceHeader = $('#soFinalReferenceHeader');
    },

    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select');

        new HSStepForm('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById('standingOrderStepFormProgress').style.display = 'none';
                document.getElementById('standingOrderStepFormContent').style.display = 'none';
                document.getElementById('standingOrderStepSuccessMessage').style.display = 'block';
                events.approveStandingOrder();
            },
            onNextStep: function () {
                if (helper.isStandingOrderReady()) {
                    events.initiateStandingOrder();
                } else if (isElementVisible('soConfirmationStep')) {
                    helper.populateSummary();
                }
                helper.scrollToTop();
            },
            onPrevStep: function () {
                soAuthHeader.text('Processing Request');
                soConfirmationSwitch.prop('checked', false);
                toggleElementsVisibility(['soAuthReferenceDisplayDiv', 'soAuthInputDisplayDiv', 'soFinishFooter']);
                toggleElementsVisibility(['standingOrderFinishBtn', 'soDeferAuthBtn', 'standingOrderAuthorizeBtn', 'soAuthorizeDiv']);
                toggleElementVisibility('soAuthProcessingDisplayDiv', true);
                toggleElementVisibility('soAuthSpinnerDiv', true);
                manageElementClass(soAuthSpinnerText, 'text-primary', true);
                manageElementClass(soAuthSpinnerText, 'text-danger');
                soAuthSpinnerText.text('');
                toggleElementsVisibility(['soAlertDiv', 'soConfirmationSwitchDiv', 'soSummaryContinueBtn']);
                helper.scrollToTop();
            }
        });

        // Currency prefix
        soSourceAccount.on('change', function () {
            const selected = $(this).find('option:selected');
            const currency = selected.data('currency') || '—';
            soAmountCurrencyAddon.text(currency);
        });

        // Beneficiary type → bank + name fields for RTGS; name auto-resolved by inquiry for INTERNAL
        soBeneficiaryType.on('change', function () {
            const type = $(this).val();
            if (type === 'RTGS') {
                toggleElementVisibility('soBeneficiaryBankDiv', true);
                toggleElementVisibility('soBeneficiaryNameDiv', true);
                soBeneficiaryBank.attr('required', true);
                soBeneficiaryName.attr('required', true);
            } else {
                toggleElementVisibility('soBeneficiaryBankDiv');
                toggleElementVisibility('soBeneficiaryNameDiv');
                soBeneficiaryBank.attr('required', false);
                soBeneficiaryName.attr('required', false);
                soBeneficiaryName.val('');
                soBeneficiaryNameHidden.val('');
                const tomInstance = soBeneficiaryBank[0] && soBeneficiaryBank[0].tomselect;
                if (tomInstance) tomInstance.setValue('', true);
            }
        });

        // End condition
        soEndCondition.on('change', function () {
            const value = $(this).val();
            if (value === 'DATE') {
                toggleElementVisibility('soTotalOccurrencesDiv');
                toggleElementVisibility('soEndDateDiv', true);
                soTotalOccurrences.attr('required', false);
                soEndDate.attr('required', true);
            } else {
                toggleElementVisibility('soEndDateDiv');
                toggleElementVisibility('soTotalOccurrencesDiv', true);
                soEndDate.attr('required', false);
                soTotalOccurrences.attr('required', true);
            }
        });

        // Amount real-time validity
        soAmount.on('input', function () {
            const value = $(this).val();
            const regex = /^\d+(\.\d{0,2})?$/;
            if (regex.test(value) && parseFloat(value) > 0) {
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                $(this).removeClass('is-valid').addClass('is-invalid');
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

        $(document).on('click', '.soDeferAuthBtn', function () {
            const id = soResourceIdHiddenInput.val();
            window.location.href = id ? '/standing-orders/' + id : '/standing-orders';
        });
    }
};

const events = {
    initiateStandingOrder: () => {
        const URL = '/api/client/standing-order/initiate';
        const request = helper.getStandingOrderRequest();

        if (isNullOrUndefined(request)) return;

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    soActionIdHiddenInput.val(response.actionId);
                    soResourceIdHiddenInput.val(response.resourceId);
                    soTokenReferenceHiddenInput.val(response.reference);
                    standingOrderFinishBtn.attr('href', '/standing-orders/' + response.resourceId);

                    toggleElementsVisibility(['soDeferAuthBtn', 'standingOrderAuthorizeBtn', 'soAuthorizeDiv'], true);
                    toggleElementsVisibility(['soFinishFooter'], true);
                    toggleElementVisibility('soAuthProcessingDisplayDiv');

                    if (response.twoFactorAuthEnabled) {
                        soAuthHeader.text('2-Step Verification');
                        soVerificationCodeSpan.text(response.reference);
                        soDeliveryChannelSpan.text(response.deliveryChannel);
                        $('.resentTokenBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        $('.resentTokenAlternateChannelBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                        toggleElementsVisibility(['soAuthReferenceDisplayDiv', 'soAuthInputDisplayDiv'], true);
                        soCodeInput1.focus();
                    } else {
                        soAuthHeader.text('Schedule Authorization');
                        toggleElementsVisibility(['soNoAuthDisplayDiv'], true);
                    }
                } else {
                    soAuthHeader.text('Standing Order Initiated');
                    standingOrderFinishBtn.attr('href', '/standing-orders/' + response.resourceId);
                    toggleElementsVisibility(['soAuthSpinnerDiv', 'soAuthImageDiv']);
                    toggleElementsVisibility(['standingOrderFinishBtn', 'soFinishFooter', 'soInitiatedImageDiv'], true);
                    soAuthSpinnerText.text(response.responseDescription);
                }
            },
            error: function (xhr) {
                soAuthHeader.text('Failed to create standing order');
                toggleElementVisibility('soAuthSpinnerDiv');
                manageElementClass(soAuthSpinnerText, 'text-primary');
                manageElementClass(soAuthSpinnerText, 'text-danger', true);
                soAuthSpinnerText.text(getSafeErrorMessage(xhr));
            }
        });
    },

    approveStandingOrder: () => {
        const URL = '/api/client/standing-order/approve';
        const request = helper.getApprovalRequest();

        if (isNullOrUndefined(request)) return;

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function (response) {
                const id = (response && response.id) || soResourceIdHiddenInput.val();
                soViewStandingOrderBtn.attr('href', '/standing-orders/' + id);
                const msg = (response && response.status === 'ACTIVE')
                    ? 'Standing order activated.'
                    : ((response && response.responseDescription) || 'Approval processed.');
                soFinalResponseHeader.text(msg);
                toggleElementsVisibility(['soFinalResponseDiv', 'soFinalSuccessImageDiv'], true);
                toggleElementsVisibility(['soFinalProcessingDiv', 'soFinalErrorImageDiv']);
                displayToaster('Request processed', msg, 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Standing order approval failed. Please try again.');
                soFinalResponseHeader.text('Request failed: ' + message);
                soViewStandingOrderBtn.attr('href', '/standing-orders/' + soResourceIdHiddenInput.val());
                toggleElementsVisibility(['soFinalResponseDiv'], true);
                toggleElementVisibility('soFinalProcessingDiv');
            }
        });
    },

    verifyInternalBeneficiary: () => {
        const sourceOption = soSourceAccount.find('option:selected');
        const currency = sourceOption.data('currency');
        const accountNumber = soBeneficiaryAccount.val();

        if (!accountNumber) {
            soAlertHeader.text('Beneficiary account is required');
            soAlertText.text('Please return to the details step and enter a beneficiary account.');
            toggleElementVisibility('soAlertDiv', true);
            return;
        }

        $.ajax({
            type: 'GET',
            url: '/api/client/' + clientId + '/account/' + accountNumber + '/inquiry?currency=' + currency,
            success: function (response) {
                if (!isNullOrUndefined(response) && !isNullOrUndefined(response.currency) && !isNullOrUndefined(response.accountNumber)) {
                    if (currency === response.currency) {
                        // Override beneficiary name with the actual account holder name
                        soBeneficiaryNameHidden.val(response.name);
                        soBeneficiaryNameSpan.text(response.name);
                        toggleElementsVisibility(['soConfirmationSwitchDiv', 'soSummaryContinueBtn'], true);
                    } else {
                        soAlertHeader.text('Cross currency not allowed');
                        soAlertText.html('Source account currency (<strong>' + currency + '</strong>) differs from beneficiary account currency (<strong>' + response.currency + '</strong>).<br>Please return to the details step to fix.');
                        toggleElementVisibility('soAlertDiv', true);
                    }
                } else {
                    soAlertHeader.text('Beneficiary account not found');
                    soAlertText.text('We could not find the beneficiary account. Please return to the details step and verify.');
                    toggleElementVisibility('soAlertDiv', true);
                }
            },
            error: function () {
                soAlertHeader.text('Failed to verify beneficiary account');
                soAlertText.text('Something went wrong looking up the beneficiary account. Please try again later.');
                toggleElementVisibility('soAlertDiv', true);
            }
        });
    },

    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/client/standing-order/resendToken';
        if (useAlternateChannel) URL = '/api/client/standing-order/resendToken/alternateChannel';

        const request = {
            actionId: soActionIdHiddenInput.val(),
            reference: soTokenReferenceHiddenInput.val()
        };

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            beforeSend: function () {
                toggleElementVisibility('soAuthProcessingDisplayDiv', true);
                toggleElementsVisibility(['soAuthReferenceDisplayDiv', 'soAuthInputDisplayDiv', 'soFinishFooter']);
            },
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    soVerificationCodeSpan.text(response.reference);
                    soDeliveryChannelSpan.text(response.deliveryChannel);
                    soActionIdHiddenInput.val(response.actionId);
                    soTokenReferenceHiddenInput.val(response.reference);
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
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to resend code. Please try again.'), 'error');
            },
            complete: function () {
                toggleElementVisibility('soAuthProcessingDisplayDiv');
                toggleElementsVisibility(['soAuthReferenceDisplayDiv', 'soAuthInputDisplayDiv', 'soFinishFooter'], true);
                soCodeInput1.focus();
            }
        });
    }
};

const helper = {
    populateSummary: () => {
        // Reset transient summary state
        toggleElementsVisibility(['soAlertDiv', 'soConfirmationSwitchDiv', 'soSummaryContinueBtn']);
        soConfirmationSwitch.prop('checked', false);

        // Source account display = whatever the option text already shows (masked + currency).
        // Server holds the canonical unmasked account number; the client never needs it.
        const sourceOption = soSourceAccount.find('option:selected');
        soSourceAccountSpan.text(sourceOption.text());

        const type = soBeneficiaryType.val();
        soBeneficiaryTypeSpan.text(type === 'RTGS' ? 'RTGS Transfer' : 'Internal Transfer');

        if (type === 'RTGS') {
            const bankText = soBeneficiaryBank.find('option:selected').text();
            soBeneficiaryBankSpan.text(bankText || '—');
            toggleElementVisibility('soBeneficiaryBankSpanDiv', true);
        } else {
            toggleElementVisibility('soBeneficiaryBankSpanDiv');
        }

        soBeneficiaryAccountSpan.text(soBeneficiaryAccount.val());
        // For RTGS the user types the name; for INTERNAL it's filled in by the inquiry below.
        soBeneficiaryNameSpan.text(type === 'RTGS' ? soBeneficiaryName.val() : '');

        const startDate = soStartDate.val();
        soStartDateSpan.text(startDate ? moment(startDate).format('DD MMM YYYY') : '');

        const endValue = soEndCondition.val();
        if (endValue === 'DATE') {
            soEndConditionLabelSpan.text('End Date');
            soEndConditionValueSpan.text(soEndDate.val() ? moment(soEndDate.val()).format('DD MMM YYYY') : '');
        } else {
            soEndConditionLabelSpan.text('Number of Payments');
            soEndConditionValueSpan.text(soTotalOccurrences.val());
        }

        const narrationVal = soNarration.val();
        if (narrationVal && narrationVal.trim()) {
            soNarrationSpan.text(narrationVal);
            toggleElementVisibility('soNarrationSpanDiv', true);
        } else {
            toggleElementVisibility('soNarrationSpanDiv');
        }

        soRequireAuthPerExecutionSpan.text(soRequireAuthPerExecutionSwitch.is(':checked') ? 'Yes' : 'No');
        soBeneficiaryDetailsOnStatementSpan.text(soBeneficiaryDetailsOnStatementSwitch.is(':checked') ? 'Yes' : 'No');

        soCurrencySpan.text(sourceOption.data('currency') || '');
        soAmountSpan.text(formatAmount(soAmount.val()));

        // For Internal, verify the beneficiary account exists and currency matches before allowing continue.
        // For RTGS we cannot inquire on external banks, so reveal directly.
        if (type === 'INTERNAL') {
            events.verifyInternalBeneficiary();
        } else {
            toggleElementsVisibility(['soConfirmationSwitchDiv', 'soSummaryContinueBtn'], true);
        }
    },

    scrollToTop: (el = '.js-step-form') => {
        el = document.querySelector(el);
        if (!el) return;
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        });
    },

    getStandingOrderRequest: () => {
        const sourceOption = soSourceAccount.find('option:selected');
        const type = soBeneficiaryType.val();
        const endValue = soEndCondition.val();

        // Only sourceAccountId is sent — server resolves sourceAccount, sourceAccountName,
        // and currency from the validated linked account so the unmasked number never has to
        // exist in the wire payload.
        return {
            sourceAccountId: sourceOption.val(),
            amount: Number(soAmount.val()),
            extendedType: type,
            beneficiaryAccount: soBeneficiaryAccount.val(),
            beneficiaryName: type === 'RTGS' ? soBeneficiaryName.val() : soBeneficiaryNameHidden.val(),
            beneficiaryBankId: type === 'RTGS' ? soBeneficiaryBank.val() : null,
            frequency: 'MONTHLY',
            startDate: soStartDate.val(),
            endDate: endValue === 'DATE' ? soEndDate.val() : null,
            totalOccurrences: endValue === 'OCCURRENCES' ? Number(soTotalOccurrences.val()) : null,
            narration: soNarration.val() || null,
            requireAuthPerExecution: soRequireAuthPerExecutionSwitch.is(':checked'),
            beneficiaryDetailsOnStatement: soBeneficiaryDetailsOnStatementSwitch.is(':checked')
        };
    },

    getApprovalRequest: () => {
        return {
            actionId: soActionIdHiddenInput.val(),
            reference: soTokenReferenceHiddenInput.val(),
            token: soAuthCodeInput.val() || null,
            status: 'APPROVED'
        };
    },

    isStandingOrderReady: () => {
        const fields = [soSourceAccount, soAmount, soBeneficiaryType, soBeneficiaryAccount,
            soStartDate, soConfirmationSwitch];

        if (soBeneficiaryType.val() === 'RTGS') {
            fields.push(soBeneficiaryBank);
            fields.push(soBeneficiaryName);
        } else {
            // INTERNAL: name comes from inquiry — only ready if hidden value is populated
            if (!soBeneficiaryNameHidden.val()) return false;
        }

        if (soEndCondition.val() === 'DATE') {
            fields.push(soEndDate);
        } else {
            fields.push(soTotalOccurrences);
        }

        return areInputsValid(fields);
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    initializeOtpEvents('#so-otp-input', '#soAuthCodeInput', 'soAuthSpinnerText');
    setup.onClickEvents();
    setup.initializeComponents();
});
