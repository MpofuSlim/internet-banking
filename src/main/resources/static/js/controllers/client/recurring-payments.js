let clientId;
let recurringPaymentsDataTable;
let createRecurringPaymentForm;
let sourceAccount, amount, beneficiaryType, beneficiaryAccount, beneficiaryName, beneficiaryBankSelect, beneficiaryBankDiv;
let frequency, startDate, endCondition, totalOccurrences, totalOccurrencesDiv, endDate, endDateDiv;
let narration, requireAuthPerExecution, beneficiaryDetailsOnStatement, amountCurrencyAddon;
let createSubmitBtn, createCancelBtn, createDeferBtn, createViewBtn;
let createFormStage, createAuthStage, createPendingApprovalStage;
let createActionIdInput, createTokenReferenceInput, createAuthCodeInput;
let createDeliveryChannelSpan, createVerificationCodeSpan, createAuthInputTextDiv, createAuthInputText;
let createResendTokenBtn, createResendAlternateBtn;
let createProcessingDiv, createOtpContentDiv, createNoAuthDiv, createPendingMessage;
let createResourceId;

const STAGE = {FORM: 'createFormStage', AUTH: 'createAuthStage', PENDING_APPROVAL: 'createPendingApprovalStage'};

$(document).ready(function () {
    initializeCsrf();
    setup.bindUI();
    setup.initializeDataTable();
    setup.initializeComponents();
    setup.onClickEvents();
    initializeCreateOtpEvents();
});

const setup = {

    bindUI: () => {
        createRecurringPaymentForm = $('#createRecurringPaymentForm');
        sourceAccount = $('#sourceAccount');
        amount = $('#amount');
        beneficiaryType = $('#beneficiaryType');
        beneficiaryAccount = $('#beneficiaryAccount');
        beneficiaryName = $('#beneficiaryName');
        beneficiaryBankSelect = $('#beneficiaryBankSelect');
        beneficiaryBankDiv = $('#beneficiaryBankDiv');
        frequency = $('#frequency');
        startDate = $('#startDate');
        endCondition = $('#endCondition');
        totalOccurrences = $('#totalOccurrences');
        totalOccurrencesDiv = $('#totalOccurrencesDiv');
        endDate = $('#endDate');
        endDateDiv = $('#endDateDiv');
        narration = $('#narration');
        requireAuthPerExecution = $('#requireAuthPerExecution');
        beneficiaryDetailsOnStatement = $('#beneficiaryDetailsOnStatement');
        amountCurrencyAddon = $('#amountCurrencyAddon');
        createSubmitBtn = $('#createSubmitBtn');
        createCancelBtn = $('#createCancelBtn');
        createDeferBtn = $('#createDeferBtn');
        createViewBtn = $('#createViewBtn');
        createFormStage = $('#createFormStage');
        createAuthStage = $('#createAuthStage');
        createPendingApprovalStage = $('#createPendingApprovalStage');
        createActionIdInput = $('#createActionIdInput');
        createTokenReferenceInput = $('#createTokenReferenceInput');
        createAuthCodeInput = $('#createAuthCodeInput');
        createDeliveryChannelSpan = $('#createDeliveryChannelSpan');
        createVerificationCodeSpan = $('#createVerificationCodeSpan');
        createAuthInputTextDiv = $('#createAuthInputTextDiv');
        createAuthInputText = $('#createAuthInputText');
        createResendTokenBtn = $('#createResendTokenBtn');
        createResendAlternateBtn = $('#createResendAlternateBtn');
        createProcessingDiv = $('#createProcessingDiv');
        createOtpContentDiv = $('#createOtpContentDiv');
        createNoAuthDiv = $('#createNoAuthDiv');
        createPendingMessage = $('#createPendingMessage');
    },

    initializeDataTable: () => {
        const columns = [
            {
                data: 'created',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
                }
            },
            {
                data: 'beneficiaryName',
                render: function (data, type, row) {
                    var sub = row.beneficiaryAccount ? '<small class="text-secondary d-block">' + row.beneficiaryAccount + '</small>' : '';
                    return (data || '-') + sub;
                }
            },
            {
                data: 'amount',
                render: function (data, type, row) {
                    if (data == null) return '-';
                    return (row.currency ? row.currency + ' ' : '') + Number(data).toFixed(2);
                }
            },
            {
                data: 'frequency',
                render: function (data) {
                    return data ? data.replaceAll('_', ' ') : '-';
                }
            },
            {
                data: 'nextExecutionDate',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY') : '-';
                }
            },
            {
                data: 'status',
                render: function (data) {
                    return getRecurringPaymentStatusBadge(data);
                }
            },
            {
                data: 'id',
                orderable: false,
                render: function (data) {
                    return '<a href="/recurring-payments/' + data + '" class="btn btn-sm btn-white">' +
                        '<i class="bi bi-eye me-1"></i>View</a>';
                }
            }
        ];

        recurringPaymentsDataTable = initServerSideDataTable(
            '#recurringPaymentsDataTable',
            '/api/client/recurring-payment/paginated',
            columns,
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
    },

    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');

        // Source account → currency
        sourceAccount.on('change', function () {
            var selected = $(this).find('option:selected');
            var currency = selected.data('currency') || '—';
            amountCurrencyAddon.text(currency);
        });

        // Beneficiary type → toggle bank field for RTGS
        beneficiaryType.on('change', function () {
            var type = $(this).val();
            if (type === 'RTGS') {
                toggleElementVisibility('beneficiaryBankDiv', true);
                beneficiaryBankSelect.attr('required', true);
            } else {
                toggleElementVisibility('beneficiaryBankDiv');
                beneficiaryBankSelect.attr('required', false);
            }
        });

        // End condition toggle
        endCondition.on('change', function () {
            var value = $(this).val();
            if (value === 'DATE') {
                toggleElementVisibility('totalOccurrencesDiv');
                toggleElementVisibility('endDateDiv', true);
                totalOccurrences.attr('required', false);
                endDate.attr('required', true);
            } else {
                toggleElementVisibility('endDateDiv');
                toggleElementVisibility('totalOccurrencesDiv', true);
                endDate.attr('required', false);
                totalOccurrences.attr('required', true);
            }
        });

        // Amount real-time validation
        amount.on('input', function () {
            var value = $(this).val();
            if (value && !/^\d+(\.\d{0,2})?$/.test(value)) {
                $(this).addClass('is-invalid');
            } else {
                $(this).removeClass('is-invalid');
            }
        });
    },

    onClickEvents: () => {
        createSubmitBtn.on('click', function () {
            if (isElementVisible(STAGE.FORM)) {
                submitCreateSchedule();
            } else if (isElementVisible(STAGE.AUTH)) {
                submitApprovalToken();
            }
        });

        createResendTokenBtn.on('click', function () {
            resendAuthToken(false);
        });

        createResendAlternateBtn.on('click', function () {
            resendAuthToken(true);
        });

        createDeferBtn.on('click', function () {
            $('#createRecurringPaymentModal').modal('hide');
            if (createResourceId) {
                window.location.href = '/recurring-payments/' + createResourceId;
            }
        });

        $('#createRecurringPaymentModal').on('hidden.bs.modal', function () {
            resetCreateModal();
        });
    }
};

function submitCreateSchedule() {

    var sourceOption = sourceAccount.find('option:selected');
    if (!sourceOption.val()) {
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }

    var amountValue = amount.val();
    if (!amountValue || !/^\d+(\.\d{0,2})?$/.test(amountValue) || Number(amountValue) <= 0) {
        amount.addClass('is-invalid');
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }

    var type = beneficiaryType.val();
    if (!type || !beneficiaryAccount.val() || !beneficiaryName.val()) {
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }

    if (type === 'RTGS' && !beneficiaryBankSelect.val()) {
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }

    if (!startDate.val()) {
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }

    var endValue = endCondition.val();
    if (endValue === 'OCCURRENCES' && (!totalOccurrences.val() || totalOccurrences.val() < 2)) {
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }
    if (endValue === 'DATE' && !endDate.val()) {
        createRecurringPaymentForm.addClass('was-validated');
        return;
    }

    disableFormSubmit(true, createSubmitBtn);
    disableFormSubmit(true, createCancelBtn);
    toggleElementsVisibility(['createOtpContentDiv', 'createNoAuthDiv']);
    toggleElementVisibility('createProcessingDiv', true);
    showStage(STAGE.AUTH);

    var payload = {
        sourceAccountId: sourceOption.val(),
        sourceAccount: sourceOption.data('account-number'),
        sourceAccountName: sourceOption.data('account-name'),
        currency: sourceOption.data('currency'),
        amount: Number(amountValue),
        extendedType: type,
        beneficiaryAccount: beneficiaryAccount.val(),
        beneficiaryName: beneficiaryName.val(),
        beneficiaryBankId: type === 'RTGS' ? beneficiaryBankSelect.val() : null,
        frequency: frequency.val(),
        startDate: startDate.val(),
        endDate: endValue === 'DATE' ? endDate.val() : null,
        totalOccurrences: endValue === 'OCCURRENCES' ? Number(totalOccurrences.val()) : null,
        narration: narration.val() || null,
        requireAuthPerExecution: requireAuthPerExecution.is(':checked'),
        beneficiaryDetailsOnStatement: beneficiaryDetailsOnStatement.is(':checked')
    };

    $.ajax({
        url: '/api/client/recurring-payment/initiate',
        type: 'POST',
        contentType: 'application/json; charset=utf-8',
        data: JSON.stringify(payload),
        success: function (response) {
            toggleElementVisibility('createProcessingDiv');
            disableFormSubmit(false, createSubmitBtn);
            disableFormSubmit(false, createCancelBtn);

            if (isSuccessfulResponse(response)) {
                createActionIdInput.val(response.actionId);
                createTokenReferenceInput.val(response.reference);
                createResourceId = response.resourceId;

                toggleElementVisibility('createCancelBtn');
                toggleElementVisibility('createDeferBtn', true);

                if (response.twoFactorAuthEnabled) {
                    if (response.deliveryChannel) {
                        createDeliveryChannelSpan.text(response.deliveryChannel);
                        createResendTokenBtn.text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        createResendAlternateBtn.text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                    }
                    if (response.reference) {
                        createVerificationCodeSpan.text(response.reference);
                    }
                    toggleElementVisibility('createOtpContentDiv', true);
                    toggleElementVisibility('createNoAuthDiv');
                    createSubmitBtn.text('Verify');
                    $('#createCodeInput1').focus();
                } else {
                    toggleElementVisibility('createNoAuthDiv', true);
                    toggleElementVisibility('createOtpContentDiv');
                    createSubmitBtn.text('Authorize');
                }
                showStage(STAGE.AUTH);
            } else {
                createResourceId = response.resourceId;
                createPendingMessage.text(response.responseDescription || 'Your recurring payment has been initiated and is pending approval.');
                if (response.resourceId) createViewBtn.attr('href', '/recurring-payments/' + response.resourceId);
                toggleElementVisibility('createSubmitBtn');
                toggleElementVisibility('createCancelBtn');
                toggleElementVisibility('createViewBtn', true);
                showStage(STAGE.PENDING_APPROVAL);
                $('#recurringPaymentsDataTable').DataTable().ajax.reload(null, false);
            }
        },
        error: function (xhr) {
            toggleElementVisibility('createProcessingDiv');
            showStage(STAGE.FORM);
            disableFormSubmit(false, createSubmitBtn);
            disableFormSubmit(false, createCancelBtn);
            var message = getSafeErrorMessage(xhr, 'Failed to create recurring payment');
            displayToaster('Request failed', message, 'error');
        }
    });
}

function submitApprovalToken() {

    var token = null;
    if (isElementVisible('createOtpContentDiv')) {
        token = createAuthCodeInput.val();
        if (!token || token.trim().length < 6) {
            createAuthInputText.text('Enter complete verification code');
            toggleElementVisibility('createAuthInputTextDiv', true);
            return;
        }
    }

    toggleElementVisibility('createAuthInputTextDiv');
    toggleElementsVisibility(['createSubmitBtn', 'createDeferBtn']);
    toggleElementVisibility('createOtpContentDiv');
    toggleElementVisibility('createNoAuthDiv');
    toggleElementVisibility('createProcessingDiv', true);

    var payload = {
        actionId: createActionIdInput.val(),
        reference: createTokenReferenceInput.val(),
        token: token,
        status: 'APPROVED'
    };

    $.ajax({
        url: '/api/client/recurring-payment/approve',
        type: 'POST',
        contentType: 'application/json; charset=utf-8',
        data: JSON.stringify(payload),
        success: function (response) {
            var msg = response.status === 'ACTIVE'
                ? 'Recurring payment activated.'
                : (response.responseDescription || 'Approval processed.');
            displayToaster('Request processed', msg, 'success');
            $('#recurringPaymentsDataTable').DataTable().ajax.reload(null, false);
            $('#createRecurringPaymentModal').modal('hide');
        },
        error: function (xhr) {
            toggleElementVisibility('createProcessingDiv');
            toggleElementsVisibility(['createSubmitBtn', 'createDeferBtn'], true);
            if (!createAuthCodeInput.val()) {
                toggleElementVisibility('createNoAuthDiv', true);
            } else {
                toggleElementVisibility('createOtpContentDiv', true);
                $('.create-code-input').val('');
                createAuthCodeInput.val('');
            }
            var message = getSafeErrorMessage(xhr, 'Approval failed');
            createAuthInputText.text(message);
            toggleElementVisibility('createAuthInputTextDiv', true);
        }
    });
}

function resendAuthToken(useAlternateChannel) {

    var url = useAlternateChannel
        ? '/api/client/recurring-payment/resendToken/alternateChannel'
        : '/api/client/recurring-payment/resendToken';

    var resendRequest = {
        actionId: createActionIdInput.val(),
        reference: createTokenReferenceInput.val()
    };

    createResendTokenBtn.prop('disabled', true);
    createResendAlternateBtn.prop('disabled', true);
    $('.create-code-input').val('');
    createAuthCodeInput.val('');
    toggleElementVisibility('createAuthInputTextDiv');
    toggleElementVisibility('createOtpContentDiv');
    toggleElementVisibility('createProcessingDiv', true);

    $.ajax({
        url: url,
        type: 'POST',
        contentType: 'application/json; charset=utf-8',
        data: JSON.stringify(resendRequest),
        success: function (response) {
            if (isSuccessfulResponse(response)) {
                createTokenReferenceInput.val(response.reference);
                createActionIdInput.val(response.actionId);
                if (response.reference) createVerificationCodeSpan.text(response.reference);
                if (response.deliveryChannel) {
                    createDeliveryChannelSpan.text(response.deliveryChannel);
                    if (useAlternateChannel) {
                        createResendTokenBtn.text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        createResendAlternateBtn.text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                    }
                }
                displayToaster('Request processed', response.responseDescription, 'success');
            } else {
                displayToaster('Request failed', response.responseDescription, 'error');
            }
        },
        error: function (xhr) {
            var message = getSafeErrorMessage(xhr, 'Failed to resend code');
            displayToaster('Request failed', message, 'error');
        },
        complete: function () {
            toggleElementVisibility('createProcessingDiv');
            toggleElementVisibility('createOtpContentDiv', true);
            createResendTokenBtn.prop('disabled', false);
            createResendAlternateBtn.prop('disabled', false);
            $('#createCodeInput1').focus();
        }
    });
}

function showStage(stage) {
    toggleElementsVisibility([STAGE.FORM, STAGE.AUTH, STAGE.PENDING_APPROVAL]);
    toggleElementVisibility(stage, true);
}

function resetCreateModal() {
    createRecurringPaymentForm[0].reset();
    createRecurringPaymentForm.removeClass('was-validated');
    showStage(STAGE.FORM);
    createSubmitBtn.removeClass('disabled').removeAttr('data-original-text').text('Create Schedule');
    createCancelBtn.removeClass('disabled').removeAttr('data-original-text');
    toggleElementsVisibility(['beneficiaryBankDiv', 'endDateDiv', 'createAuthInputTextDiv', 'createProcessingDiv',
        'createNoAuthDiv', 'createDeferBtn', 'createViewBtn']);
    toggleElementsVisibility(['totalOccurrencesDiv', 'createOtpContentDiv', 'createCancelBtn', 'createSubmitBtn'], true);
    amountCurrencyAddon.text('—');
    amount.removeClass('is-invalid');
    createResourceId = null;
    $('.create-code-input').val('');
    createAuthCodeInput.val('');
    createAuthInputText.text('');

    [sourceAccount, beneficiaryType, beneficiaryBankSelect, endCondition].forEach(function ($el) {
        var instance = $el[0] && $el[0].tomselect;
        if (instance) instance.setValue('', true);
    });
    var freqInstance = frequency[0] && frequency[0].tomselect;
    if (freqInstance) freqInstance.setValue('MONTHLY', true);
    var endInstance = endCondition[0] && endCondition[0].tomselect;
    if (endInstance) endInstance.setValue('OCCURRENCES', true);
}

function initializeCreateOtpEvents() {
    initializeOtpEvents('#create-otp-input', '#createAuthCodeInput', 'createAuthInputText');
}
