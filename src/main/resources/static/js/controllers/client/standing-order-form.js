let standingOrderForm;

// Swap the beneficiary-bank tom-select to the eligible list for the selected external type (RTGS/ZIPIT).
function populateSoBankOptions(banks) {
    const instance = soBeneficiaryBank && soBeneficiaryBank[0] && soBeneficiaryBank[0].tomselect;
    if (!instance) return;
    instance.clear(true);
    instance.clearOptions();
    (banks || []).forEach(function (bank) {
        instance.addOption({value: bank.bin, text: bank.name});
    });
    instance.refreshOptions(false);
}
let soSourceAccount, soAmount, soAmountCurrencyAddon;
let soBeneficiaryType, soBeneficiaryBank, soBeneficiaryBankDiv;
let soBeneficiaryAccount, soBeneficiaryName, soBeneficiaryNameDiv, soBeneficiaryNameHidden;
let soStartDate, soEndCondition, soTotalOccurrences, soTotalOccurrencesDiv, soEndDate, soEndDateDiv;
let soNarration, soRequireAuthPerExecutionSwitch, soBeneficiaryDetailsOnStatementSwitch;
let soImttWaiverSwitch, soImttWaiverReason;
let soConfirmationSwitch;

let soSourceAccountSpan, soBeneficiaryTypeSpan, soBeneficiaryBankSpan, soBeneficiaryBankSpanDiv;
let soBeneficiaryAccountSpan, soBeneficiaryNameSpan;
let soStartDateSpan, soEndConditionLabelSpan, soEndConditionValueSpan;
let soNarrationSpan, soNarrationSpanDiv;
let soRequireAuthPerExecutionSpan, soBeneficiaryDetailsOnStatementSpan;
let soImttWaivedSpan, soImttWaiverReasonSpan;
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
        soImttWaiverSwitch = $('#soImttWaiverSwitch');
        soImttWaiverReason = $('#soImttWaiverReason');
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
        soImttWaivedSpan = $('#soImttWaivedSpan');
        soImttWaiverReasonSpan = $('#soImttWaiverReasonSpan');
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
        soCodeInput1 = $('#twoStepCodeInput1');
        soAuthCodeInput = $('#soAuthCodeInput');
        standingOrderFinishBtn = $('#standingOrderFinishBtn');
        soViewStandingOrderBtn = $('#soViewStandingOrderBtn');
        soFinalResponseHeader = $('#soFinalResponseHeader');
        soFinalReferenceHeader = $('#soFinalReferenceHeader');
    },

    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select');

        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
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
        }));

        // Currency prefix
        soSourceAccount.on('change', function () {
            const selected = $(this).find('option:selected');
            const currency = selected.data('currency') || '—';
            soAmountCurrencyAddon.text(currency);
        });

        // Beneficiary type → bank + name fields for RTGS/ZIPIT; name auto-resolved by inquiry for INTERNAL
        soBeneficiaryType.on('change', function () {
            const type = $(this).val();
            if (type === 'RTGS' || type === 'ZIPIT') {
                // RTGS and ZIPIT share the external-bank form; only the eligible bank list differs.
                populateSoBankOptions(type === 'ZIPIT' ? window.zipitBanksData : window.rtgsBanksData);
                toggleElementVisibility('soBeneficiaryBankDiv', true);
                soBeneficiaryBank.attr('required', true);
                // RTGS needs a beneficiary name; ZIPIT does not (the destination bank resolves it).
                if (type === 'RTGS') {
                    toggleElementVisibility('soBeneficiaryNameDiv', true);
                    soBeneficiaryName.attr('required', true);
                } else {
                    toggleElementVisibility('soBeneficiaryNameDiv');
                    soBeneficiaryName.attr('required', false);
                    soBeneficiaryName.val('');
                }
            } else {
                toggleElementVisibility('soBeneficiaryBankDiv');
                toggleElementVisibility('soBeneficiaryNameDiv');
                soBeneficiaryBank.attr('required', false);
                soBeneficiaryName.attr('required', false);
                soBeneficiaryName.val('');
                soBeneficiaryNameHidden.val('');
            }
        });

        // End condition — only reveal the matching input once the user picks one
        soEndCondition.on('change', function () {
            const value = $(this).val();
            if (value === 'DATE') {
                toggleElementVisibility('soTotalOccurrencesDiv');
                toggleElementVisibility('soEndDateDiv', true);
                soTotalOccurrences.attr('required', false);
                soEndDate.attr('required', true);
            } else if (value === 'OCCURRENCES') {
                toggleElementVisibility('soEndDateDiv');
                toggleElementVisibility('soTotalOccurrencesDiv', true);
                soEndDate.attr('required', false);
                soTotalOccurrences.attr('required', true);
            } else {
                toggleElementsVisibility(['soTotalOccurrencesDiv', 'soEndDateDiv']);
                soEndDate.attr('required', false);
                soTotalOccurrences.attr('required', false);
            }
        });

        // Earliest start is tomorrow (server requires next business day);
        // end date must be after start date
        const tomorrowIso = moment().add(1, 'day').format('YYYY-MM-DD');
        soStartDate.attr('min', tomorrowIso);
        soEndDate.attr('min', tomorrowIso);

        soStartDate.on('change', function () {
            const startVal = $(this).val();
            if (!startVal) return;

            const start = moment(startVal);
            const dow = start.day(); // 0 = Sunday, 6 = Saturday
            if (dow === 0 || dow === 6) {
                $(this).val('');
                soEndDate.attr('min', tomorrowIso);
                displayToaster('Invalid start date',
                    'Payments do not run on weekends. Please pick a weekday.', 'error');
                return;
            }

            const minEnd = start.clone().add(1, 'day').format('YYYY-MM-DD');
            soEndDate.attr('min', minEnd);
            if (soEndDate.val() && soEndDate.val() <= startVal) {
                soEndDate.val('');
            }
        });

        // IMTT waiver — reveal reason dropdown only when toggled on
        soImttWaiverSwitch.on('change', function () {
            toggleElementVisibility('soImttWaiverReasonDiv', this.checked);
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
        soBeneficiaryTypeSpan.text(type === 'ZIPIT' ? 'ZIPIT Transfer'
            : (type === 'RTGS' ? 'RTGS Transfer' : 'Internal Transfer'));

        if (type === 'RTGS' || type === 'ZIPIT') {
            const bankText = soBeneficiaryBank.find('option:selected').text();
            soBeneficiaryBankSpan.text(bankText || '—');
            toggleElementVisibility('soBeneficiaryBankSpanDiv', true);
        } else {
            toggleElementVisibility('soBeneficiaryBankSpanDiv');
        }

        soBeneficiaryAccountSpan.text(soBeneficiaryAccount.val());
        // RTGS: the user types the name. ZIPIT: no name (destination bank resolves it) — hide the row.
        // INTERNAL: inquiry fills it.
        toggleElementVisibility('soBeneficiaryNameSpanDiv', type !== 'ZIPIT');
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

        const imttWaived = soImttWaiverSwitch.is(':checked');
        soImttWaivedSpan.text(imttWaived ? 'Yes' : 'No');
        if (imttWaived) {
            soImttWaiverReasonSpan.text(soImttWaiverReason.find('option:selected').text());
            toggleElementVisibility('soImttWaiverReasonSpanDiv', true);
        } else {
            toggleElementVisibility('soImttWaiverReasonSpanDiv');
        }

        soCurrencySpan.text(sourceOption.data('currency') || '');
        // soCurrencySpan already shows the code — pass '' so the amount renders bare and avoids "GBP $150.00"
        soAmountSpan.text(formatAmount(soAmount.val(), ''));

        // "What to expect" — execution day-of-month (capped at 28 to mirror the server)
        // and a friendly date range derived from the chosen end condition.
        if (startDate) {
            const startMoment = moment(startDate);
            const cappedDay = Math.min(startMoment.date(), 28);
            $('#soWtxDayOfMonth').text(helper.ordinal(cappedDay));
            if (endValue === 'DATE' && soEndDate.val()) {
                $('#soWtxDateRange').text(' from ' + startMoment.format('MMMM YYYY') +
                    ' until ' + moment(soEndDate.val()).format('MMMM YYYY'));
            } else if (endValue === 'OCCURRENCES' && soTotalOccurrences.val()) {
                $('#soWtxDateRange').text(' for ' + soTotalOccurrences.val() +
                    ' payments starting ' + startMoment.format('MMMM YYYY'));
            } else {
                $('#soWtxDateRange').text('');
            }
        } else {
            $('#soWtxDayOfMonth').text('—');
            $('#soWtxDateRange').text('');
        }

        // For Internal, verify the beneficiary account exists and currency matches before allowing continue.
        // For RTGS we cannot inquire on external banks, so reveal directly.
        if (type === 'INTERNAL') {
            events.verifyInternalBeneficiary();
        } else {
            toggleElementsVisibility(['soConfirmationSwitchDiv', 'soSummaryContinueBtn'], true);
        }
    },

    ordinal: (n) => {
        const s = ['th', 'st', 'nd', 'rd'];
        const v = n % 100;
        return n + (s[(v - 20) % 10] || s[v] || s[0]);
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
            beneficiaryName: type === 'RTGS' ? soBeneficiaryName.val() : (type === 'INTERNAL' ? soBeneficiaryNameHidden.val() : null),
            beneficiaryBankId: (type === 'RTGS' || type === 'ZIPIT') ? soBeneficiaryBank.val() : null,
            beneficiaryBankName: (type === 'RTGS' || type === 'ZIPIT') ? soBeneficiaryBank.find('option:selected').text() : null,
            frequency: 'MONTHLY',
            startDate: soStartDate.val(),
            endDate: endValue === 'DATE' ? soEndDate.val() : null,
            totalOccurrences: endValue === 'OCCURRENCES' ? Number(soTotalOccurrences.val()) : null,
            narration: soNarration.val() || null,
            requireAuthPerExecution: soRequireAuthPerExecutionSwitch.is(':checked'),
            beneficiaryDetailsOnStatement: soBeneficiaryDetailsOnStatementSwitch.is(':checked'),
            imttWaived: soImttWaiverSwitch.is(':checked'),
            imttWaiverReason: soImttWaiverSwitch.is(':checked')
                ? soImttWaiverReason.find('option:selected').text()
                : null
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
            soStartDate, soEndCondition, soConfirmationSwitch];

        if (soBeneficiaryType.val() === 'RTGS' || soBeneficiaryType.val() === 'ZIPIT') {
            fields.push(soBeneficiaryBank);
            // RTGS requires a beneficiary name; ZIPIT does not (destination bank resolves it).
            if (soBeneficiaryType.val() === 'RTGS') {
                fields.push(soBeneficiaryName);
            }
        } else {
            // INTERNAL: name comes from inquiry — only ready if hidden value is populated
            if (!soBeneficiaryNameHidden.val()) return false;
        }

        const endValue = soEndCondition.val();
        if (endValue === 'DATE') {
            fields.push(soEndDate);
        } else if (endValue === 'OCCURRENCES') {
            fields.push(soTotalOccurrences);
        } else {
            return false;
        }

        return areInputsValid(fields);
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    // OTP boxes now come from the shared fragment (standard #otp-input / twoStepCodeInput* ids);
    // this wizard keeps its own hidden code input + status text.
    initializeOtpEvents('#otp-input', '#soAuthCodeInput', 'soAuthSpinnerText');
    setup.onClickEvents();
    setup.initializeComponents();
});
