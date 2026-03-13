/**
 * Back Office Batch Payments Controller
 * Handles batch payment upload with account validation via account inquiry.
 * Supports single-source (default) and multi-source modes.
 */
let batchUploadModal, batchUploadForm, accountVerificationSwitch, bulkDebitSwitch, includeBeneficiaryDetailsSwitch;
let csvFileInput, sourceAccountInput, batchReferenceInput, batchTypeInput, batchImttWaiverReasonInput;
let formResetBtn, formSubmitBtn, validateAccountBtn;
let accountDetailsSection, batchFormFields, accountValidationSection;
let sourceAccountDisplay, accountNameDisplay, currencyHidden;
let multiSourceSwitch, multiSourceCurrencyDiv, multiSourceCurrency;
let batchDataTableInstance;
let isAccountValidated = false;
let isMultiSourceMode = false;

const setup = {
    bindUI: () => {
        batchUploadForm = $('#batchUploadForm');
        batchUploadModal = $('#batchUploadModal');
        sourceAccountInput = $('#batchSourceAccount');
        batchReferenceInput = $('#batchReference');
        batchImttWaiverReasonInput = $('#batchImttWaiverReason');
        batchTypeInput = $('#batchType');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
        validateAccountBtn = $('#validateAccountBtn');
        csvFileInput = $('#batchCsvFile');
        accountVerificationSwitch = $('#accountVerificationSwitch');
        bulkDebitSwitch = $('#bulkDebitSwitch');
        includeBeneficiaryDetailsSwitch = $('#includeBeneficiaryDetailsSwitch');

        // Progressive disclosure elements
        accountDetailsSection = $('#accountDetailsSection');
        batchFormFields = $('#batchFormFields');
        accountValidationSection = $('#accountValidationSection');
        sourceAccountDisplay = $('#sourceAccountDisplay');
        accountNameDisplay = $('#accountNameDisplay');
        currencyHidden = $('#currencyHidden');

        // Multi-source elements
        multiSourceSwitch = $('#multiSourceSwitch');
        multiSourceCurrencyDiv = $('#multiSourceCurrencyDiv');
        multiSourceCurrency = $('#multiSourceCurrency');
    },
    loadData: () => {
        events.loadTableData();
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');

        batchTypeInput.on('change', function () {
            if (batchTypeInput.val() === 'INTERNAL_TRANSFER' && !isMultiSourceMode) {
                toggleElementsVisibility(['accountVerificationSwitchDiv', 'bulkDebitSwitchDiv'], true);
            } else {
                accountVerificationSwitch.prop('checked', false);
                bulkDebitSwitch.prop('checked', false);
                toggleElementsVisibility(['accountVerificationSwitchDiv', 'bulkDebitSwitchDiv'], false);
            }
        });

        bulkDebitSwitch.on('change', function () {
            if (this.checked) {
                includeBeneficiaryDetailsSwitch.prop('checked', false);
                toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', false);
            } else {
                toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', true);
            }
        });

        // Multi-source toggle
        multiSourceSwitch.on('change', function () {
            isMultiSourceMode = this.checked;

            if (isMultiSourceMode) {
                // Hide account validation and details sections
                toggleElementVisibility('accountValidationSection', false);
                toggleElementVisibility('accountDetailsSection', false);
                // Show currency dropdown
                toggleElementVisibility('multiSourceCurrencyDiv', true);
                // Show batch form fields and submit button immediately
                batchFormFields.removeClass('d-none');
                formSubmitBtn.removeClass('d-none');
                // Hide bulk debit toggle (multi-source forces INDIVIDUAL)
                bulkDebitSwitch.prop('checked', false);
                toggleElementVisibility('bulkDebitSwitchDiv', false);
                // Mark as validated (no account validation needed)
                isAccountValidated = true;

                // Initialize TomSelect on newly visible elements
                HSCore.components.HSTomSelect.init('#batchType');
                HSCore.components.HSTomSelect.init('#batchImttWaiverReason');
                HSCore.components.HSTomSelect.init('#multiSourceCurrency');
            } else {
                // Restore single-source flow
                toggleElementVisibility('accountValidationSection', true);
                toggleElementVisibility('multiSourceCurrencyDiv', false);
                // Hide form fields until account is validated
                accountDetailsSection.addClass('d-none');
                batchFormFields.addClass('d-none');
                formSubmitBtn.addClass('d-none');
                // Reset validation state
                isAccountValidated = false;
                // Reset fields
                sourceAccountInput.val('');
                sourceAccountDisplay.val('');
                accountNameDisplay.val('');
                currencyHidden.val('');
            }
        });
    },
    onAccountValidate: () => {
        validateAccountBtn.on('click', function () {
            const accountNumber = sourceAccountInput.val().trim();
            if (!accountNumber) {
                displayToaster('Validation Error', 'Please enter a source account number', 'warning');
                return;
            }
            events.validateAccount(accountNumber);
        });

        // Allow Enter key to trigger validation
        sourceAccountInput.on('keypress', function (e) {
            if (e.which === 13) {
                e.preventDefault();
                validateAccountBtn.click();
            }
        });
    },
    onFormSubmit: () => {
        batchUploadForm.submit(function (event) {
            event.preventDefault();
            event.stopPropagation();

            if (!isAccountValidated) {
                displayToaster('Validation Error', 'Please validate the source account first', 'warning');
                return;
            }

            if (isMultiSourceMode && !multiSourceCurrency.val()) {
                displayToaster('Validation Error', 'Please select a currency for the batch', 'warning');
                return;
            }

            let batchEntryValidationMode = 'NO_VALIDATION';
            if (batchTypeInput.val() === 'INTERNAL_TRANSFER' && !isMultiSourceMode) {
                batchEntryValidationMode = accountVerificationSwitch.is(':checked') ? 'PRE_APPROVAL' : 'POST_APPROVAL';
            }

            if (event.target.checkValidity()) {
                const formData = new FormData(this);
                formData.append("batchFile", csvFileInput.prop('files')[0]);
                formData.append("batchReference", batchReferenceInput.val());
                formData.append("batchType", batchTypeInput.val());
                formData.append("batchImttWaiverReason", batchImttWaiverReasonInput.val());
                formData.append("batchEntryValidationMode", batchEntryValidationMode);
                formData.append("addBeneficiaryDetailsOnStatement", includeBeneficiaryDetailsSwitch.is(':checked') ? 'true' : 'false');
                formData.append("multiSourceAccount", isMultiSourceMode ? 'true' : 'false');

                if (isMultiSourceMode) {
                    formData.append("batchSourceAccount", "");
                    formData.append("sourceAccountName", "");
                    formData.append("currency", multiSourceCurrency.val());
                    formData.append("debitMode", "INDIVIDUAL");
                } else {
                    formData.append("batchSourceAccount", sourceAccountInput.val());
                    formData.append("sourceAccountName", accountNameDisplay.val());
                    formData.append("currency", currencyHidden.val());
                    formData.append("debitMode", bulkDebitSwitch.is(':checked') ? 'BULK' : 'INDIVIDUAL');
                }

                events.uploadNewBatch(formData);
            }
        });
    },
    modalEvents: () => {
        batchUploadModal.on('hidden.bs.modal', function (e) {
            // Reset form
            batchUploadForm[0].reset();

            // Reset multi-source state
            isMultiSourceMode = false;
            multiSourceSwitch.prop('checked', false);
            toggleElementVisibility('multiSourceCurrencyDiv', false);

            // Reset progressive disclosure state
            toggleElementVisibility('accountValidationSection', true);
            accountDetailsSection.addClass('d-none');
            batchFormFields.addClass('d-none');
            formSubmitBtn.addClass('d-none');

            // Reset validate button state
            $('#validateBtnText').removeClass('d-none');
            $('#validateBtnSpinner').addClass('d-none');
            validateAccountBtn.prop('disabled', false);

            // Clear display fields
            sourceAccountDisplay.val('');
            accountNameDisplay.val('');
            currencyHidden.val('');

            // Reset validation state
            isAccountValidated = false;

            // Reset switches visibility
            toggleElementsVisibility(['accountVerificationSwitchDiv', 'bulkDebitSwitchDiv'], false);
            toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', true);
        });
    }
}

const events = {
    loadTableData: () => {
        const columns = [
            {
                data: "created",
                render: function (data) {
                    return moment(data).format("DD MMM YYYY HH:mm");
                }
            },
            {
                data: "type",
                render: function (data) {
                    return toTitleCase(data);
                }
            },
            {
                data: "sourceAccount",
                render: function (data, type, row) {
                    return row.multiSourceAccount ? 'Multiple' : (data || 'N/A');
                }
            },
            {
                data: "reference"
            },
            {
                data: "status",
                render: function (data) {
                    return getTranDisplayBadge(data, data, '', true);
                }
            },
            {
                data: "id",
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/back-office/batch-payments/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        batchDataTableInstance = initServerSideDataTable(
            '#batchDataTable',
            '/api/back-office/batch/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                }
            }
        );
    },
    reloadTableData: () => {
        if (batchDataTableInstance) {
            batchDataTableInstance.ajax.reload(null, false);
        }
    },
    validateAccount: (accountNumber) => {
        // Show loading state
        $('#validateBtnText').addClass('d-none');
        $('#validateBtnSpinner').removeClass('d-none');
        validateAccountBtn.prop('disabled', true);

        $.ajax({
            url: `/api/back-office/accounts/${accountNumber}/details`,
            type: "GET",
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    let accountName = response.firstName + ' ' + response.lastName;
                    sourceAccountDisplay.val(accountNumber + ' (' + response.currency + ')');
                    accountNameDisplay.val(accountName);
                    currencyHidden.val(response.currency);

                    // Hide validation section, show account details and form fields
                    accountValidationSection.addClass('d-none');
                    accountDetailsSection.removeClass('d-none');
                    batchFormFields.removeClass('d-none');
                    formSubmitBtn.removeClass('d-none');

                    // Set validation state
                    isAccountValidated = true;

                    // Initialize TomSelect on newly visible elements
                    HSCore.components.HSTomSelect.init('#batchType');
                    HSCore.components.HSTomSelect.init('#batchImttWaiverReason');

                    displayToaster('Account Validated', 'Account details retrieved successfully', 'success');
                } else {
                    displayToaster('Validation Failed', response.responseDescription || 'Account validation failed', 'error');
                }
            },
            error: function (xhr) {
                const errorMessage = xhr.responseJSON?.message || xhr.responseJSON?.responseDescription || 'Failed to validate account';
                displayToaster('Validation Failed', errorMessage, 'error');
            },
            complete: function () {
                // Reset loading state
                $('#validateBtnText').removeClass('d-none');
                $('#validateBtnSpinner').addClass('d-none');
                validateAccountBtn.prop('disabled', false);
            }
        });
    },
    uploadNewBatch: (formData) => {
        $.ajax({
            url: "/api/back-office/batch",
            type: "POST",
            data: formData,
            processData: false,
            contentType: false,
            beforeSend: function (msg) {
                disableFormSubmit(true, formSubmitBtn);
                disableFormSubmit(true, formResetBtn);
            },
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    batchUploadModal.modal('hide');
                    displayToaster('Request processed', response.responseDescription, 'success');
                    redirectToUrl(`/back-office/batch-payments/${response.resourceId}`);
                } else {
                    displayToaster('Request failed', response.responseDescription, 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', (xhr.responseJSON?.message || "Upload failed"), 'error');
            },
            complete: function (data) {
                disableFormSubmit(false, formSubmitBtn);
                disableFormSubmit(false, formResetBtn);
            }
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.onAccountValidate();
    setup.onFormSubmit();
    setup.initializeComponents();
    initializeCsrf();
    setup.loadData();
});
