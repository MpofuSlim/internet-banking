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
let sourceBranchSwitchDiv, sourceBranchToggle, sourceBranchSelect;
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
        sourceBranchSwitchDiv = $('#sourceBranchSwitchDiv');
        sourceBranchToggle = $('#sourceBranchToggle');
        sourceBranchSelect = $('#sourceBranchSelect');
    },
    loadData: () => {
        events.loadTableData();
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');

        batchTypeInput.on('change', function () {
            // Account verification resolves beneficiary names before approval — only internal transfers can
            // be looked up, so it stays internal-only. Bulk debit is offered for EVERY transfer type, but
            // still only in single-source mode: with many source accounts there is no single account to
            // debit the basket total from (multi-source forces INDIVIDUAL server-side too).
            const canVerifyAccounts = batchTypeInput.val() === 'INTERNAL_TRANSFER';
            if (!canVerifyAccounts) {
                accountVerificationSwitch.prop('checked', false);
            }
            toggleElementVisibility('accountVerificationSwitchDiv', canVerifyAccounts);

            if (isMultiSourceMode) {
                bulkDebitSwitch.prop('checked', false);
            }
            toggleElementVisibility('bulkDebitSwitchDiv', !isMultiSourceMode);
        });

        bulkDebitSwitch.on('change', function () {
            if (this.checked) {
                includeBeneficiaryDetailsSwitch.prop('checked', false);
                toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', false);
            } else {
                toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', true);
            }
        });

        sourceBranchToggle.on('change', function () {
            const show = this.checked;
            toggleElementVisibility('sourceBranchSelectDiv', show);
            sourceBranchSelect.prop('required', show);
            if (!show) {
                const ts = sourceBranchSelect[0]?.tomselect;
                if (ts) ts.clear(true);
            }
        });

        // Multi-source toggle
        multiSourceSwitch.on('change', function () {
            isMultiSourceMode = this.checked;

            if (isMultiSourceMode) {
                // Hide account validation and details sections
                toggleElementVisibility('accountValidationSection', false);
                toggleElementVisibility('accountDetailsSection', false);
                helper.resetSourceBranch();
                // Show currency dropdown
                toggleElementVisibility('multiSourceCurrencyDiv', true);
                // Show batch form fields and submit button immediately
                toggleElementsVisibility(['batchFormFields', 'formSubmitBtn'], true);
                // Hide bulk debit toggle (multi-source forces INDIVIDUAL)
                bulkDebitSwitch.prop('checked', false);
                toggleElementVisibility('bulkDebitSwitchDiv', false);
                // Show account verification if batch type is already INTERNAL_TRANSFER
                if (batchTypeInput.val() === 'INTERNAL_TRANSFER') {
                    toggleElementVisibility('accountVerificationSwitchDiv', true);
                }
                // Mark as validated (no account validation needed)
                isAccountValidated = true;
                // Remove required from hidden source account field so checkValidity() passes
                sourceAccountInput.prop('required', false);
                // Currency select is required in multi-source mode
                multiSourceCurrency.prop('required', true);
            } else {
                // Restore single-source flow
                toggleElementVisibility('accountValidationSection', true);
                toggleElementVisibility('multiSourceCurrencyDiv', false);
                // Back to one source account, so the basket can be debited once again — offer it. (Without
                // this the switch stays hidden until the batch type is changed, since that is the only other
                // thing that shows it.)
                toggleElementVisibility('bulkDebitSwitchDiv', true);
                // Hide form fields until account is validated
                toggleElementsVisibility(['accountDetailsSection', 'batchFormFields', 'formSubmitBtn']);
                // Reset validation state
                isAccountValidated = false;
                // Restore required on source account field
                sourceAccountInput.prop('required', true);
                multiSourceCurrency.prop('required', false);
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

            let batchEntryValidationMode = 'NO_VALIDATION';
            if (batchTypeInput.val() === 'INTERNAL_TRANSFER') {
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

                    const branchCode = helper.getSelectedSourceBranch();
                    if (branchCode) {
                        formData.append("sourceAccountBranch", branchCode);
                    }
                }

                events.uploadNewBatch(formData);
            }
        });
    },
    modalEvents: () => {
        batchUploadModal.on('hidden.bs.modal', function (e) {
            // Reset form and clear validation state
            batchUploadForm[0].reset();
            batchUploadForm.removeClass('was-validated');

            // Reset TomSelect instances to sync with native form reset
            var batchTypeTS = batchTypeInput[0]?.tomselect;
            if (batchTypeTS) batchTypeTS.clear(true);
            var imttTS = batchImttWaiverReasonInput[0]?.tomselect;
            if (imttTS) imttTS.setValue('None', true);
            var currencyTS = multiSourceCurrency[0]?.tomselect;
            if (currencyTS) currencyTS.clear(true);

            // Reset multi-source state
            isMultiSourceMode = false;
            multiSourceSwitch.prop('checked', false);
            toggleElementVisibility('multiSourceCurrencyDiv', false);

            // Reset progressive disclosure state
            toggleElementVisibility('accountValidationSection', true);
            toggleElementsVisibility(['accountDetailsSection', 'batchFormFields', 'formSubmitBtn']);

            // Reset validate button state
            toggleElementVisibility('validateBtnText', true);
            toggleElementVisibility('validateBtnSpinner');
            validateAccountBtn.prop('disabled', false);

            // Clear display fields
            sourceAccountInput.val('');
            sourceAccountDisplay.val('');
            accountNameDisplay.val('');
            currencyHidden.val('');

            // Reset validation state
            isAccountValidated = false;
            sourceAccountInput.prop('required', true);
            multiSourceCurrency.prop('required', false);

            // Reset switches visibility
            toggleElementsVisibility(['accountVerificationSwitchDiv', 'bulkDebitSwitchDiv'], false);
            toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', true);

            helper.resetSourceBranch();
        });
    }
}

const helper = {
    getSelectedSourceBranch: () => {
        if (sourceBranchToggle && sourceBranchToggle.is(':checked') && sourceBranchSelect.val()) {
            return sourceBranchSelect.val();
        }
        return null;
    },
    resetSourceBranch: () => {
        if (sourceBranchToggle) {
            sourceBranchToggle.prop('checked', false);
            toggleElementVisibility('sourceBranchSwitchDiv', false);
            toggleElementVisibility('sourceBranchSelectDiv', false);
            sourceBranchSelect.prop('required', false);
            const ts = sourceBranchSelect[0]?.tomselect;
            if (ts) ts.clear(true);
        }
    },
    applyBranchToggleVisibility: (branchId) => {
        if (!sourceBranchToggle || sourceBranchToggle.length === 0) return;
        const hasBranch = !isNullOrUndefined(branchId) && String(branchId).trim().length > 0;
        if (!hasBranch) {
            toggleElementVisibility('sourceBranchSwitchDiv', true);
        } else {
            helper.resetSourceBranch();
        }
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
        toggleElementVisibility('validateBtnText');
        toggleElementVisibility('validateBtnSpinner', true);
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
                    toggleElementVisibility('accountValidationSection');
                    toggleElementsVisibility(['accountDetailsSection', 'batchFormFields', 'formSubmitBtn'], true);

                    helper.applyBranchToggleVisibility(response.branchId);

                    // Set validation state
                    isAccountValidated = true;

                    displayToaster('Account Validated', 'Account details retrieved successfully', 'success');
                } else {
                    displayToaster('Validation Failed', response.responseDescription || 'Account validation failed', 'error');
                }
            },
            error: function (xhr) {
                const errorMessage = getSafeErrorMessage(xhr, 'Failed to validate account');
                displayToaster('Validation Failed', errorMessage, 'error');
            },
            complete: function () {
                // Reset loading state
                toggleElementVisibility('validateBtnText', true);
                toggleElementVisibility('validateBtnSpinner');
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
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Upload failed'), 'error');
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
