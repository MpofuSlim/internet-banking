let clientId;
let beneficiariesDataTable;
let createBeneficiaryForm, beneficiaryType, beneficiaryAlias, beneficiaryAccountNumber,
    beneficiaryCurrency, beneficiaryAccountName, beneficiaryBankSelect, beneficiaryBankDiv, beneficiaryAccountNameDiv;
let validateAccountBtn, validateAccountBtnDiv, accountValidationSuccess, accountValidationError;
let createSubmitBtn, createCancelBtn;
let createFormStage, createAuthStage, createPendingApprovalStage;
let createActionIdInput, createTokenReferenceInput, createAuthCodeInput;
let createDeliveryChannelSpan, createVerificationCodeSpan, createAuthInputTextDiv, createAuthInputText;
let createResendTokenBtn, createResendAlternateBtn;
let createProcessingDiv, createOtpContentDiv, createNoAuthDiv, createDeferBtn, createViewBtn, createPendingMessage;
let createResourceId;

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
        createBeneficiaryForm = $('#createBeneficiaryForm');
        beneficiaryType = $('#beneficiaryType');
        beneficiaryAlias = $('#beneficiaryAlias');
        beneficiaryAccountNumber = $('#beneficiaryAccountNumber');
        beneficiaryCurrency = $('#beneficiaryCurrency');
        beneficiaryAccountName = $('#beneficiaryAccountName');
        beneficiaryBankSelect = $('#beneficiaryBankSelect');
        beneficiaryBankDiv = $('#beneficiaryBankDiv');
        beneficiaryAccountNameDiv = $('#beneficiaryAccountNameDiv');
        validateAccountBtn = $('#validateAccountBtn');
        validateAccountBtnDiv = $('#validateAccountBtnDiv');
        accountValidationSuccess = $('#accountValidationSuccess');
        accountValidationError = $('#accountValidationError');
        createSubmitBtn = $('#createSubmitBtn');
        createCancelBtn = $('#createCancelBtn');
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
        createDeferBtn = $('#createDeferBtn');
        createViewBtn = $('#createViewBtn');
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
                data: 'name',
                render: function (data) {
                    return escapeHtml(data || '-');
                }
            },
            {
                data: 'accountNumber',
                render: function (data, type, row) {
                    if (!data) return '-';
                    return escapeHtml(data) + (row.currency ? ' (' + escapeHtml(row.currency) + ')' : '');
                }
            },
            {
                data: 'type',
                render: function (data) {
                    return humanizeWithAcronyms(data);
                }
            },
            {
                data: 'status',
                render: function (data) {
                    return getBeneficiaryStatusBadge(data);
                }
            },
            {
                data: 'id',
                orderable: false,
                render: function (data) {
                    return '<a href="/beneficiaries/' + data + '" class="btn btn-sm btn-white">' +
                        '<i class="bi bi-eye me-1"></i>View</a>';
                }
            }
        ];

        beneficiariesDataTable = initServerSideDataTable(
            '#beneficiariesDataTable',
            '/api/client/beneficiary/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                createdRow: function (row, data) {
                    // Whole row opens the beneficiary; guards leave links/buttons and text selections alone.
                    $(row).css('cursor', 'pointer').on('click', function (e) {
                        if ($(e.target).closest('a, button').length) return;
                        if (window.getSelection().toString().length) return;
                        window.location.href = '/beneficiaries/' + data.id;
                    });
                }
            }
        );
    },

    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');

        // Currency/account change handler - clear validation state and require revalidation
        beneficiaryCurrency.on('change', function () {
            clearInternalValidation();
        });

        beneficiaryAccountNumber.on('input', function () {
            if (beneficiaryType.val() === 'INTERNAL_TRANSFER') {
                clearInternalValidation();
            }
        });

        // Type change handler
        beneficiaryType.on('change', function () {
            var type = $(this).val();
            beneficiaryAccountName.val('');
            toggleElementsVisibility(['accountValidationSuccess', 'accountValidationError']);

            if (type === 'RTGS_TRANSFER' || type === 'ZIPIT_TRANSFER') {
                // RTGS and ZIPIT share the external-bank form; only the eligible bank list differs.
                populateBankOptions(type === 'ZIPIT_TRANSFER' ? window.zipitBanksData : window.rtgsBanksData);
                toggleElementVisibility('beneficiaryBankDiv', true);
                toggleElementVisibility('validateAccountBtnDiv');
                beneficiaryBankSelect.attr('required', true);
                // RTGS needs an account name; ZIPIT does not — the destination bank resolves it.
                if (type === 'RTGS_TRANSFER') {
                    toggleElementVisibility('beneficiaryAccountNameDiv', true);
                    beneficiaryAccountName.attr('required', true).prop('readOnly', false);
                } else {
                    toggleElementVisibility('beneficiaryAccountNameDiv');
                    beneficiaryAccountName.attr('required', false).prop('readOnly', false);
                }
            } else if (type === 'INTERNAL_TRANSFER') {
                toggleElementsVisibility(['beneficiaryBankDiv', 'beneficiaryAccountNameDiv']);
                toggleElementVisibility('validateAccountBtnDiv', true);
                beneficiaryBankSelect.attr('required', false);
                beneficiaryAccountName.attr('required', false).prop('readOnly', true);
            } else {
                toggleElementsVisibility(['beneficiaryBankDiv', 'beneficiaryAccountNameDiv', 'validateAccountBtnDiv']);
                beneficiaryAccountName.prop('readOnly', false);
            }
        });
    },

    onClickEvents: () => {
        // Validate INTERNAL account
        validateAccountBtn.on('click', function () {
            var accountNumber = beneficiaryAccountNumber.val();
            if (!accountNumber) return;

            toggleElementsVisibility(['accountValidationSuccess', 'accountValidationError']);
            validateAccountBtn.prop('disabled', true).html(
                '<span class="spinner-border spinner-border-sm me-1"></span>Validating...'
            );

            $.ajax({
                url: '/api/client/' + clientId + '/account/' + accountNumber + '/inquiry?currency=' + beneficiaryCurrency.val(),
                type: 'GET',
                success: function (response) {
                    if (response && response.name) {
                        accountValidationSuccess.text('Account verified');
                        toggleElementVisibility('accountValidationSuccess', true);
                        beneficiaryAccountName.val(response.name);
                        toggleElementVisibility('beneficiaryAccountNameDiv', true);
                    } else {
                        accountValidationError.text('Invalid account number');
                        toggleElementVisibility('accountValidationError', true);
                    }
                },
                error: function () {
                    accountValidationError.text('Failed to validate account');
                    toggleElementVisibility('accountValidationError', true);
                },
                complete: function () {
                    validateAccountBtn.prop('disabled', false).html(
                        '<i class="bi-check-circle me-1"></i>Validate'
                    );
                }
            });
        });

        // Create submit
        createSubmitBtn.on('click', function () {
            var currentStage = getCurrentStage();

            if (currentStage === STAGE.FORM) {
                submitCreateBeneficiary();
            } else if (currentStage === STAGE.AUTH) {
                submitApprovalToken();
            }
        });

        // Resend OTP token
        createResendTokenBtn.on('click', function () {
            resendAuthToken(false);
        });

        // Resend OTP token via alternate channel
        createResendAlternateBtn.on('click', function () {
            resendAuthToken(true);
        });

        // Authorize later — navigate to beneficiary details page
        createDeferBtn.on('click', function () {
            $('#createBeneficiaryModal').modal('hide');
            if (createResourceId) {
                window.location.href = '/beneficiaries/' + createResourceId;
            }
        });

        // Reset modal on close
        $('#createBeneficiaryModal').on('hidden.bs.modal', function () {
            resetCreateModal();
        });

        // TomSelect can render an empty/stale dropdown if its value was cleared while the modal
        // was hidden (Bootstrap sets display:none on close). Sync each instance when the modal
        // re-opens so options are visible on the next interaction.
        $('#createBeneficiaryModal').on('shown.bs.modal', function () {
            [beneficiaryType, beneficiaryBankSelect, beneficiaryCurrency].forEach(function ($el) {
                var ts = $el && $el[0] && $el[0].tomselect;
                if (ts) ts.sync();
            });
        });
    }
};

const STAGE = { FORM: 'createFormStage', AUTH: 'createAuthStage', PENDING_APPROVAL: 'createPendingApprovalStage' };

function getCurrentStage() {
    if (isElementVisible(STAGE.FORM)) return STAGE.FORM;
    return STAGE.AUTH;
}

// Swap the bank tom-select to the eligible list for the selected external transfer type (RTGS/ZIPIT).
function populateBankOptions(banks) {
    var instance = beneficiaryBankSelect[0] && beneficiaryBankSelect[0].tomselect;
    if (!instance) return;
    instance.clear(true);
    instance.clearOptions();
    (banks || []).forEach(function (bank) {
        instance.addOption({value: bank.bin, text: bank.name});
    });
    instance.refreshOptions(false);
}

function submitCreateBeneficiary() {
    var type = beneficiaryType.val();
    if (!type || !beneficiaryAlias.val() || !beneficiaryAccountNumber.val()) {
        createBeneficiaryForm.addClass('was-validated');
        return;
    }

    if (type === 'INTERNAL_TRANSFER' && !beneficiaryAccountName.val()) {
        accountValidationError.text('Please validate the account number first');
        toggleElementVisibility('accountValidationError', true);
        return;
    }

    // RTGS needs bank + account name; ZIPIT needs only the bank (destination bank resolves the name).
    if (type === 'RTGS_TRANSFER'
        && (!beneficiaryBankSelect.val() || !beneficiaryAccountName.val())) {
        createBeneficiaryForm.addClass('was-validated');
        return;
    }
    if (type === 'ZIPIT_TRANSFER' && !beneficiaryBankSelect.val()) {
        createBeneficiaryForm.addClass('was-validated');
        return;
    }

    disableFormSubmit(true, createSubmitBtn);
    disableFormSubmit(true, createCancelBtn);
    toggleElementsVisibility(['createOtpContentDiv', 'createNoAuthDiv']);
    toggleElementVisibility('createProcessingDiv', true);
    showStage(STAGE.AUTH);

    var payload = {
        name: beneficiaryAlias.val(),
        type: type,
        accountNumber: beneficiaryAccountNumber.val(),
        currency: beneficiaryCurrency.val(),
        accountName: beneficiaryAccountName.val() || null,
        bankId: (type === 'RTGS_TRANSFER' || type === 'ZIPIT_TRANSFER') ? beneficiaryBankSelect.val() : null
    };

    $.ajax({
        url: '/api/client/beneficiary/',
        type: 'POST',
        contentType: 'application/json; charset=utf-8',
        data: JSON.stringify(payload),
        success: function (response) {
            toggleElementVisibility('createProcessingDiv');
            disableFormSubmit(false, createSubmitBtn);
            disableFormSubmit(false, createCancelBtn);

            if (isSuccessfulResponse(response)) {
                // SIMPLE auth: show authorization step
                createActionIdInput.val(response.actionId);
                createTokenReferenceInput.val(response.reference);
                createResourceId = response.resourceId;

                toggleElementVisibility('createCancelBtn');
                toggleElementVisibility('createDeferBtn', true);

                if (response.twoFactorAuthEnabled) {
                    // 2FA enabled: show OTP inputs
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
                    $('#twoStepCodeInput1').focus();
                } else {
                    // 2FA disabled: show simple authorize view
                    toggleElementVisibility('createNoAuthDiv', true);
                    toggleElementVisibility('createOtpContentDiv');
                    createSubmitBtn.text('Authorize');
                }

                showStage(STAGE.AUTH);
            } else {
                // BASIC/EXTENDED auth: beneficiary created and pending approval
                createResourceId = response.resourceId;
                createPendingMessage.text(response.responseDescription || 'Your beneficiary has been created and is pending approval.');
                createViewBtn.attr('href', '/beneficiaries/' + response.resourceId);
                toggleElementVisibility('createSubmitBtn');
                toggleElementVisibility('createCancelBtn');
                toggleElementVisibility('createViewBtn', true);
                showStage(STAGE.PENDING_APPROVAL);
                $('#beneficiariesDataTable').DataTable().ajax.reload(null, false);
            }
        },
        error: function (xhr) {
            toggleElementVisibility('createProcessingDiv');
            showStage(STAGE.FORM);
            disableFormSubmit(false, createSubmitBtn);
            disableFormSubmit(false, createCancelBtn);
            var message = getSafeErrorMessage(xhr, 'Failed to create beneficiary');
            displayToaster('Request failed', message, 'error');
        }
    });
}

function submitApprovalToken() {
    var token = null;
    // Only validate token if OTP content is visible (2FA enabled)
    if (isElementVisible('createOtpContentDiv')) {
        token = createAuthCodeInput.val();
        if (!token || token.trim().length < 6) {
            createAuthInputText.text('Enter complete verification code');
            toggleElementVisibility('createAuthInputTextDiv', true);
            return;
        }
    }

    toggleElementVisibility('createAuthInputTextDiv');

    // Hide footer buttons and show processing spinner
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
        url: '/api/client/beneficiary/approve',
        type: 'POST',
        contentType: 'application/json; charset=utf-8',
        data: JSON.stringify(payload),
        success: function (response) {
            var statusMsg = response.status === 'ACTIVE' ? 'Beneficiary approved and active.' :
                (response.responseDescription || 'Approval processed.');
            displayToaster('Request processed', statusMsg, 'success');
            $('#beneficiariesDataTable').DataTable().ajax.reload(null, false);
            $('#createBeneficiaryModal').modal('hide');
        },
        error: function (xhr) {
            // Hide spinner, restore buttons, show appropriate view for retry
            toggleElementVisibility('createProcessingDiv');
            toggleElementsVisibility(['createSubmitBtn', 'createDeferBtn'], true);
            if (!createAuthCodeInput.val()) {
                toggleElementVisibility('createNoAuthDiv', true);
            } else {
                toggleElementVisibility('createOtpContentDiv', true);
                $('.code-input').val('');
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
        ? '/api/client/beneficiary/resendToken/alternateChannel'
        : '/api/client/beneficiary/resendToken';

    var resendRequest = {
        actionId: createActionIdInput.val(),
        reference: createTokenReferenceInput.val()
    };

    createResendTokenBtn.prop('disabled', true);
    createResendAlternateBtn.prop('disabled', true);
    $('.code-input').val('');
    createAuthCodeInput.val('');
    toggleElementVisibility('createAuthInputTextDiv');

    // Show processing spinner during resend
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
                if (response.reference) {
                    createVerificationCodeSpan.text(response.reference);
                }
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
            // Hide spinner, show OTP inputs
            toggleElementVisibility('createProcessingDiv');
            toggleElementVisibility('createOtpContentDiv', true);
            createResendTokenBtn.prop('disabled', false);
            createResendAlternateBtn.prop('disabled', false);
            $('#twoStepCodeInput1').focus();
        }
    });
}

function clearInternalValidation() {
    toggleElementsVisibility(['accountValidationSuccess', 'accountValidationError', 'beneficiaryAccountNameDiv']);
    beneficiaryAccountName.val('');
}

function showStage(stage) {
    toggleElementsVisibility([STAGE.FORM, STAGE.AUTH, STAGE.PENDING_APPROVAL]);
    toggleElementVisibility(stage, true);
}

function resetCreateModal() {
    createBeneficiaryForm[0].reset();
    createBeneficiaryForm.removeClass('was-validated');
    showStage(STAGE.FORM);
    createSubmitBtn.removeClass('disabled').removeAttr('data-original-text').text('Create Beneficiary');
    createCancelBtn.removeClass('disabled').removeAttr('data-original-text');
    toggleElementsVisibility(['beneficiaryBankDiv', 'beneficiaryAccountNameDiv', 'validateAccountBtnDiv',
        'accountValidationSuccess', 'accountValidationError', 'createAuthInputTextDiv', 'createProcessingDiv',
        'createNoAuthDiv', 'createDeferBtn', 'createViewBtn']);
    toggleElementsVisibility(['createOtpContentDiv', 'createCancelBtn', 'createSubmitBtn'], true);
    beneficiaryAccountName.val('').prop('readOnly', false);
    createResourceId = null;
    // Reset 6-digit OTP inputs
    $('.code-input').val('');
    createAuthCodeInput.val('');
    createAuthInputText.text('');

    // Reset TomSelect instances to sync with native form reset
    var typeInstance = beneficiaryType[0].tomselect;
    if (typeInstance) typeInstance.setValue('', true);

    var bankInstance = beneficiaryBankSelect[0].tomselect;
    if (bankInstance) {
        bankInstance.setValue('', true);
    }

    var currencyInstance = beneficiaryCurrency[0].tomselect;
    if (currencyInstance) {
        var firstCurrency = beneficiaryCurrency.find('option:first').val();
        currencyInstance.setValue(firstCurrency || 'USD', true);
    }
}

function initializeCreateOtpEvents() {
    // OTP boxes now come from the shared fragment (standard #otp-input / twoStepCodeInput* ids);
    // this modal keeps its own hidden code input + helper text.
    initializeOtpEvents('#otp-input', '#createAuthCodeInput', 'createAuthInputText');
}
