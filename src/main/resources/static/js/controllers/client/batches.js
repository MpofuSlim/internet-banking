let batchUploadModal, batchUploadForm, accountVerificationSwitch, bulkDebitSwitch, includeBeneficiaryDetailsSwitch;
let csvFileInput, sourceAccountInput, batchReferenceInput, batchTypeInput, batchImttWaiverReasonInput;
let formResetBtn, formSubmitBtn, csvFileDefaultFeedback;
let batchDataTableInstance;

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
        csvFileInput = $('#batchCsvFile');
        csvFileDefaultFeedback = $('#batchCsvFileError').text();
        accountVerificationSwitch = $('#accountVerificationSwitch');
        bulkDebitSwitch = $('#bulkDebitSwitch');
        includeBeneficiaryDetailsSwitch = $('#includeBeneficiaryDetailsSwitch');
    },
    loadData: () => {
        events.loadTableData();
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');

        batchTypeInput.on('change', function () {
            // Account verification resolves beneficiary names before approval — only internal transfers can
            // be looked up, so it stays internal-only. Bulk debit is offered for EVERY transfer type: the
            // basket is debited once, and each beneficiary is still credited individually (internally by
            // bankers-realm, and for RTGS/ZIPIT by their own per-entry message to the other bank).
            const canVerifyAccounts = batchTypeInput.val() === 'INTERNAL_TRANSFER';
            if (!canVerifyAccounts) {
                accountVerificationSwitch.prop('checked', false);
            }
            toggleElementVisibility('accountVerificationSwitchDiv', canVerifyAccounts);
            toggleElementVisibility('bulkDebitSwitchDiv', true);
        });

        bulkDebitSwitch.on('change', function () {
            if (this.checked) {
                includeBeneficiaryDetailsSwitch.prop('checked', false);
                toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', false);
            } else {
                toggleElementVisibility('includeBeneficiaryDetailsSwitchDiv', true);
            }
        });
    },
    onFormSubmit: () => {
        batchUploadForm.submit(function (event) {
            event.preventDefault();
            event.stopPropagation();

            let batchEntryValidationMode = 'NO_VALIDATION';
            if (batchTypeInput.val() === 'INTERNAL_TRANSFER') {
                batchEntryValidationMode = accountVerificationSwitch.is(':checked') ? 'PRE_APPROVAL' : 'POST_APPROVAL';
            }

            if (event.target.checkValidity()) {
                const formData = new FormData(this);
                formData.append("batchFile", csvFileInput.prop('files')[0]);
                formData.append("batchReference", batchReferenceInput.val());
                formData.append("batchSourceAccountId", sourceAccountInput.val());
                formData.append("batchType", batchTypeInput.val());
                formData.append("batchImttWaiverReason", batchImttWaiverReasonInput.val());
                formData.append("debitMode", bulkDebitSwitch.is(':checked') ? 'BULK' : 'INDIVIDUAL');
                formData.append("batchEntryValidationMode", batchEntryValidationMode);
                formData.append("addBeneficiaryDetailsOnStatement", includeBeneficiaryDetailsSwitch.is(':checked') ? 'true' : 'false');
                events.uploadNewBatch(formData);
            }
        });
    },
    modalEvents: () => {
        batchUploadModal.on('hidden.bs.modal', function (e) {
            batchReferenceInput.text("");
            sourceAccountInput.value = "";
            batchImttWaiverReasonInput.value = "";
            batchTypeInput.value = "";
            csvFileInput.val('');
            events.clearFileError();
        });
        // A new file is the fix for a row error, so choosing one clears the old message.
        csvFileInput.on('change', events.clearFileError);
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
                data: "sourceAccount"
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
                    return "<a class='btn btn-white btn-sm' href='/batch-payments/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        batchDataTableInstance = initServerSideDataTable(
            '#clientTransactionDataTable',
            '/api/client/batch/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                createdRow: function (row, data) {
                    // Whole row opens the batch; guards leave links/buttons and text selections alone.
                    $(row).css('cursor', 'pointer').on('click', function (e) {
                        if ($(e.target).closest('a, button').length) return;
                        if (window.getSelection().toString().length) return;
                        window.location.href = '/batch-payments/' + data.id;
                    });
                }
            }
        );
    },
    reloadTableData: () => {
        if (batchDataTableInstance) {
            batchDataTableInstance.ajax.reload(null, false);
        }
    },
    uploadNewBatch: (formData) => {
        $.ajax({
            url: "/api/client/batch/",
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
                    redirectToUrl(`/batch-payments/${response.resourceId}`);
                } else {
                    displayToaster('Request failed', response.responseDescription, 'error');
                    // The refusal names a row and what to do about it — too long to read before the
                    // toast auto-hides, so it also stays on the file field until a new file is chosen.
                    // Drop the browser-validation state first: `.was-validated :valid` outranks
                    // `.is-invalid`, so the field would keep its green border under a red message.
                    // HSBsValidation puts the class back on the next submit.
                    batchUploadForm.removeClass('was-validated');
                    showFieldError('batchCsvFile', response.responseDescription);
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
    },
    clearFileError: () => {
        csvFileInput.removeClass('is-invalid');
        $('#batchCsvFileError').text(csvFileDefaultFeedback);
    }
}

const helper = {
    getSelectedAccount(accountId) {
        return accounts.find(function (item) {
            return item.id === accountId;
        });
    },
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.onFormSubmit();
    setup.initializeComponents();
    initializeCsrf();
    setup.loadData();
});
