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
        initCharacterCounters();   // "N characters remaining" (helper.js) — consistent with the wizard
    },
    onSourceAccountChange: () => {
        const addon = $('#amountCurrencyAddon');
        const update = function () {
            const currency = sourceAccountInput.find('option:selected').data('currency');
            addon.text(currency || '—');
        };
        const ts = sourceAccountInput[0] && sourceAccountInput[0].tomselect;
        if (ts) ts.on('change', update);
        sourceAccountInput.on('change', update);
    },
    onAmountInput: () => {
        amountInput.on('input', function () {
            let value = $(this).val();
            let regex = /^\d+(\.\d{0,2})?$/;
            if (regex.test(value) && parseFloat(value) > 0) {
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                $(this).removeClass('is-valid').addClass('is-invalid');
            }
        });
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
            amountInput.removeClass('is-valid is-invalid');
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
                data: "narration",
                fnCreatedCell: function (nTd, sData, oData) {
                    $(nTd).html(escapeHtml(truncateString(oData.narration || '-', 30)));
                    if (oData.narration) $(nTd).attr('title', oData.narration);
                }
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
                    return "<a class='btn btn-white btn-sm' href='/service-requests/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        initServerSideDataTable(
            '#clientTransactionDataTable',
            '/api/client/service-request/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                createdRow: function (row, data) {
                    // Whole row opens the service request; guards leave links/buttons and text selections alone.
                    $(row).css('cursor', 'pointer').on('click', function (e) {
                        if ($(e.target).closest('a, button').length) return;
                        if (window.getSelection().toString().length) return;
                        window.location.href = '/service-requests/' + data.id;
                    });
                }
            }
        );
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
                    displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to initiate request'), 'error');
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
                legendColor = 'bg-primary';
                badgeColor = 'bg-soft-primary text-primary';
                break;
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
    setup.onAmountInput();
    setup.onFormSubmit();
    setup.initializeComponents();
    setup.onSourceAccountChange();
    initializeCsrf();
    setup.loadData();
});
