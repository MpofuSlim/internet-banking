let batchUploadModal, batchUploadForm;
let csvDropzone, sourceAccountInput, batchReferenceInput, batchTypeInput, batchImttWaiverReasonInput;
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
    },
    loadData: () => {
        events.loadTableData();
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');
        csvDropzone = new Dropzone("#csvDropzone", {
            url: "/",
            autoProcessQueue: false,
            maxFiles: 1,
            acceptedFiles: ".csv",
            dictInvalidFileType: "Only CSV files are allowed!",
            addRemoveLinks: true,
            thumbnailWidth: 300,
            thumbnailHeight: 300,
            dictRemoveFile: "",
            previewTemplate: '<div class="col h-100 mb-4">' +
                '    <div class="dz-preview dz-file-preview">' +
                '      <div class="d-flex justify-content-end dz-close-icon">' +
                '        <small class="bi-x" data-dz-remove></small>' +
                '      </div>' +
                '      <div class="dz-details d-flex">' +
                '        <div class="dz-img flex-shrink-0">' +
                '         <img class="img-fluid dz-img-inner" data-dz-thumbnail>' +
                '        </div>' +
                '        <div class="dz-file-wrapper flex-grow-1">' +
                '         <h6 class="dz-filename">' +
                '          <span class="dz-title" data-dz-name></span>' +
                '         </h6>' +
                '         <div class="dz-size" data-dz-size></div>' +
                '        </div>' +
                '      </div>' +
                '    </div>' +
                '</div>',
            init: function () {
                this.on("addedfile", function (file) {
                    // Disable Dropzone when a file is added
                    if (this.files.length > 1) {
                        this.removeFile(this.files[0]); // Remove older file
                    }
                    this.disable();
                    toggleElementVisibility('dzMessage');
                    toggleElementVisibility('fileRequiredSpan');
                });

                this.on("removedfile", function () {
                    this.enable(); // Re-enable Dropzone when file is removed
                    toggleElementVisibility('fileRequiredSpan');
                    toggleElementVisibility('dzMessage', true);
                });
            }
        });
    },
    onFormSubmit: () => {
        batchUploadForm.submit(function (event) {
                event.preventDefault();
                event.stopPropagation();

                if (event.target.checkValidity()) {
                    if (csvDropzone.getAcceptedFiles().length !== 0) {
                        const formData = new FormData(this);
                        formData.append("batchFile", csvDropzone.getAcceptedFiles()[0]);
                        formData.append("batchReference", batchReferenceInput.val());
                        formData.append("batchSourceAccountId", sourceAccountInput.val());
                        formData.append("batchType", batchTypeInput.val());
                        formData.append("batchImttWaiverReason", batchImttWaiverReasonInput.val());
                        events.uploadNewBatch(formData);
                    } else {
                        toggleElementVisibility('fileRequiredSpan', true);
                    }
                }
            }
        );
    },
    modalEvents: () => {
        batchUploadModal.on('hidden.bs.modal', function (e) {
            batchReferenceInput.text("");
            sourceAccountInput.value = "";
            batchImttWaiverReasonInput.value = "";
            batchTypeInput.value = "";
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
                    csvDropzone.removeAllFiles(true);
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
