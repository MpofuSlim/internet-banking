let batchUploadModal, batchUploadForm;
let csvFileInput, sourceAccountInput, feeAccountInput, batchReferenceInput, notificationRecipientsInput;
let formResetBtn, formSubmitBtn;
let batchDataTableInstance;

const setup = {
    bindUI: () => {
        batchUploadForm = $('#batchUploadForm');
        batchUploadModal = $('#batchUploadModal');
        sourceAccountInput = $('#batchSourceAccount');
        feeAccountInput = $('#batchFeeAccount');
        batchReferenceInput = $('#batchReference');
        notificationRecipientsInput = $('#batchNotificationRecipients');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
        csvFileInput = $('#batchCsvFile');
    },
    loadData: () => {
        events.loadTableData();
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');
    },
    onFormSubmit: () => {
        batchUploadForm.submit(function (event) {
            event.preventDefault();
            event.stopPropagation();

            if (event.target.checkValidity()) {
                const formData = new FormData();
                formData.append("batchFile", csvFileInput.prop('files')[0]);
                formData.append("batchReference", batchReferenceInput.val());
                formData.append("sourceAccountId", sourceAccountInput.val());
                formData.append("feeAccountId", feeAccountInput.val());
                formData.append("notificationEmails", notificationRecipientsInput.val());
                events.uploadNewBatch(formData);
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        batchUploadModal.on('hidden.bs.modal', function (e) {
            batchUploadForm.removeClass('was-validated');
            batchReferenceInput.val("");
            notificationRecipientsInput.val("");
            csvFileInput.val('');
            batchUploadForm[0].reset();
        })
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
                data: "reference"
            },
            {
                data: "sourceAccount"
            },
            {
                data: "status",
                render: function (data) {
                    return helper.getStatusBadge(data);
                }
            },
            {
                data: "id",
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/service-request-batches/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        batchDataTableInstance = initServerSideDataTable(
            '#clientTransactionDataTable',
            '/api/client/service-request-batch/paginated',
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
                        window.location.href = '/service-request-batches/' + data.id;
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
            url: "/api/client/service-request-batch/",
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
                    redirectToUrl(`/service-request-batches/${response.resourceId}`);
                } else {
                    displayToaster('Request failed', response.responseDescription, 'error');
                }
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Upload failed');
                displayToaster('Request failed', message, 'error');
            },
            complete: function (data) {
                disableFormSubmit(false, formSubmitBtn);
                disableFormSubmit(false, formResetBtn);
            }
        });
    }
}

const helper = {
    getStatusBadge: (status) => {
        let badgeColor, legendColor, displayText;
        displayText = status.replaceAll('_', ' ');

        switch (status) {
            case 'COMPLETED':
                displayText = 'SUBMITTED FOR PROCESSING';
                legendColor = 'bg-success';
                badgeColor = 'bg-soft-success text-success';
                break;
            case 'INITIATED':
            case 'PARTIALLY_APPROVED':
                legendColor = 'bg-primary';
                badgeColor = 'bg-soft-primary text-primary';
                break;
            case 'REJECTED':
            case 'ERROR':
                legendColor = 'bg-danger';
                badgeColor = 'bg-soft-danger text-danger';
                break;
            case 'CANCELLED':
                legendColor = 'bg-secondary';
                badgeColor = 'bg-soft-secondary text-secondary';
                break;
            default:
                legendColor = 'bg-dark';
                badgeColor = 'bg-soft-primary text-dark';
        }

        return `<span class="badge ${badgeColor}">
                <span class="legend-indicator ${legendColor}"></span>
                ${displayText}
                </span>`;
    },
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
