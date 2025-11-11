let batchUploadModal, batchUploadForm, accountVerificationSwitch, bulkDebitSwitch, includeBeneficiaryDetailsSwitch;
let csvFileInput, sourceAccountInput, batchReferenceInput, batchTypeInput, batchImttWaiverReasonInput;
let formResetBtn, formSubmitBtn;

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
            if (batchTypeInput.val() === 'INTERNAL_TRANSFER') {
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
        })
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: "/api/client/batch/all",
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    const customOptions = {
                        data: response,
                        pagination: "datatablePagination",
                        "columnDefs": [{
                            "targets": [5],
                            "orderable": false
                        }],
                        "info": {
                            "totalQty": "#datatableWithPaginationInfoTotalQty"
                        },
                        columns: [
                            {
                                "data": "created",
                                render: function (data, type, row) {
                                    if (type === "sort" || type === "type") {
                                        return data;
                                    }
                                    return moment(data).format("DD MMM YYYY HH:mm");
                                }
                            },
                            {
                                "data": "type",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(toTitleCase(oData.type));
                                }
                            },
                            {
                                "data": "sourceAccount",
                            },
                            {
                                "data": "reference"
                            },
                            {
                                "data": "status",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(getTranDisplayBadge(oData.status, oData.status, '', true));
                                }
                            },
                            {
                                "data": "id",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html("<a class='btn btn-white btn-sm'" +
                                        " href='/batch-payments/" + oData.id + "'><i" +
                                        " class='bi-eye'></i> View</a>");
                                }
                            }
                        ]
                    };
                    const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                    HSCore.components.HSDatatables.init($('#clientTransactionDataTable'), dataTableOptions);
                } else {
                    HSCore.components.HSDatatables.init($('#clientTransactionDataTable'), {});
                }
            },
            error: function (response) {
                HSCore.components.HSDatatables.init($('#clientTransactionDataTable'), {});
            }
        });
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
