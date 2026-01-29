let newServiceRequestModal, newServiceRequestForm, sourceAccountInput, feeAccountInput;
let requestInstructionsInput, requestTypeInput, notificationRecipientsInput, narrationInput;
let amountInput, formResetBtn, formSubmitBtn;

const setup = {
    bindUI: () => {
        newServiceRequestForm = $('#newServiceRequestForm');
        newServiceRequestModal = $('#newServiceRequestModal');
        sourceAccountInput = $('#sourceAccount');
        feeAccountInput = $('#feeAccount');
        requestInstructionsInput = $('#requestInstructions');
        requestTypeInput = $('#requestType');
        notificationRecipientsInput = $('#notificationRecipients');
        narrationInput = $('#narration');
        amountInput = $('#amount');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
    },
    loadData: () => {
        events.loadTableData();
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');
        new HSCountCharacters('.js-count-characters')
    },
    onFormSubmit: () => {
        newServiceRequestForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.initiateServiceRequest();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        newServiceRequestModal.on('hidden.bs.modal', function (e) {
            newServiceRequestForm.removeClass('was-validated');
            requestInstructionsInput.val("");
            notificationRecipientsInput.val("");
            narrationInput.val("");
            amountInput.val("");
            newServiceRequestForm[0].reset();
        })
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: "/api/client/service-request/all",
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    const customOptions = {
                        data: response,
                        pagination: "datatablePagination",
                        "columnDefs": [{
                            "targets": [6],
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
                                "data": "narration",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    const narration = oData.narration || '-';
                                    $(nTd).html(narration.length > 30 ? narration.substring(0, 30) + '...' : narration);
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
                                        " href='/service-requests/" + oData.id + "'><i" +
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
    initiateServiceRequest: () => {
        let URL = '/api/client/service-request/initiate';
        let httpMethod = 'POST';
        const serviceRequest = helper.getServiceRequest();

        if (!isNullOrUndefined(serviceRequest)) {
            $.ajax({
                url: URL,
                type: httpMethod,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(serviceRequest),
                beforeSend: function (msg) {
                    disableFormSubmit(true, formSubmitBtn);
                    disableFormSubmit(true, formResetBtn);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        newServiceRequestModal.modal('hide');
                        displayToaster('Request processed', response.responseDescription, 'success');
                        setTimeout(function() {
                            redirectToUrl(`/service-requests/${response.resourceId}`);
                        }, 1500);
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    displayToaster('Request failed', (xhr.responseJSON?.message || "Failed to initiate request"), 'error');
                },
                complete: function (data) {
                    disableFormSubmit(false, formSubmitBtn);
                    disableFormSubmit(false, formResetBtn);
                }
            });
        }
    }
}

const helper = {
    getSelectedAccount(accountId) {
        return accounts.find(function (item) {
            return item.id === accountId;
        });
    },
    getServiceRequest: () => {
        const emailsInput = notificationRecipientsInput.val();
        const notificationEmails = emailsInput
            ? emailsInput.split(',').map(email => email.trim()).filter(email => email.length > 0)
            : [];

        return {
            type: requestTypeInput.val(),
            sourceAccount: sourceAccountInput.val(),
            feeAccount: feeAccountInput.val(),
            amount: amountInput.val(),
            narration: narrationInput.val(),
            details: requestInstructionsInput.val(),
            notificationEmails: notificationEmails
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.onFormSubmit();
    setup.initializeComponents();
    initializeCsrf();
    setup.loadData();
});
