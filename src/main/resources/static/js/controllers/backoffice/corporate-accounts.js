let clientAccountsDataTable;
let linkAccountForm, linkClientAccountModal, formResetBtn, formSubmitBtn;
let accountNumberInput, accountNameInput, accountTypeInput, accountCurrencyInput, accountPrimaryCheckbox;
let accountDetailsDiv;

const setup = {
    bindUI: () => {
        linkClientAccountModal = $('#linkClientAccountModal');
        linkAccountForm = $('#linkAccountForm');
        accountDetailsDiv = $('#accountDetails');
        accountNumberInput = $('#accountNumber');
        accountNameInput = $('#accountName');
        accountTypeInput = $('#accountType');
        accountPrimaryCheckbox = $('#accountPrimary');
        accountCurrencyInput = $('#accountCurrency');
        clientAccountsDataTable = $('#clientAccountsDataTable');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');

    },
    onFormSubmit: () => {
        linkAccountForm.submit(function (e) {
                e.preventDefault();
                events.linkAccount();
            }
        );

    },
    loadData: () => {
        events.loadTableData();
    },
    onClickEvents: () => {
        $(document).on('click', '.getAccountDetails', function () {
            events.getAccountDetails(accountNumberInput.val())
        });
    },
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/back-office/client/${clientId}/account/all`,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    HSCore.components.HSDatatables.init($('#clientAccountsDataTable'), {
                        dom: 'Bfrtip',
                        buttons: [
                            {
                                extend: 'copy',
                                className: 'd-none'
                            },
                            {
                                extend: 'excel',
                                className: 'd-none'
                            },
                            {
                                extend: 'csv',
                                className: 'd-none'
                            },
                            {
                                extend: 'pdf',
                                className: 'd-none'
                            },
                            {
                                extend: 'print',
                                className: 'd-none'
                            },
                        ],
                        "order": [],
                        "isResponsive": false,
                        "isShowPaging": false,
                        "pageLength": 10,
                        "search": "#datatableSearch",
                        "entries": "#datatableEntries",
                        "pagination": "datatablePagination",
                        "columnDefs": [{
                            "targets": [5],
                            "orderable": false
                        }],
                        "info": {
                            "totalQty": "#datatableWithPaginationInfoTotalQty"
                        },
                        language: {
                            zeroRecords: `<div class="text-center p-4">
              <img class="mb-3" src="/svg/illustrations/oc-error.svg" alt="Image Description" style="width: 10rem;" data-hs-theme-appearance="default">
              <img class="mb-3" src="/svg/illustrations-light/oc-error.svg" alt="Image Description" style="width: 10rem;" data-hs-theme-appearance="dark">
            <p class="mb-0">No data to show</p>
            </div>`
                        },
                        destroy: true,
                        data: response,
                        columns: [
                            {
                                "data": "name",
                            },
                            {
                                "data": "mask",
                            },
                            {
                                "data": "currency"
                            },
                            {
                                "data": "defaultAccount"
                            },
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
                                "data": "id",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html("<a class='btn btn-white btn-sm'" +
                                        " href='/back-office/clients/corporates/" + oData.id + "'><i" +
                                        " class='bi-eye'></i> View</a>");
                                }
                            }
                        ]
                    });

                    const datatable = HSCore.components.HSDatatables.getItem(0)

                    $('#export-excel').click(function () {
                        datatable.button('.buttons-excel').trigger()
                    });

                    $('#export-csv').click(function () {
                        datatable.button('.buttons-csv').trigger()
                    });

                    $('#export-pdf').click(function () {
                        datatable.button('.buttons-pdf').trigger()
                    });

                    $('.js-datatable-filter').on('change', function () {
                        var $this = $(this),
                            elVal = $this.val(),
                            targetColumnIndex = $this.data('target-column-index');

                        if (elVal === 'null') elVal = ''

                        datatable.column(targetColumnIndex).search(elVal).draw();
                    });
                } else {
                    HSCore.components.HSDatatables.init($('#clientAccountsDataTable'), {});
                }
            },
            error: function () {
                HSCore.components.HSDatatables.init($('#clientAccountsDataTable'), {});
            }
        });
    },
    linkAccount: () => {
        const successNote = 'Account was successfully linked';
        let URL = `/api/back-office/client/${clientId}/account`;
        let httpMethod = 'POST';
        const clientAccount = helpers.getClientAccount();

        if (!isNullOrUndefined(clientAccount)) {
            console.log(clientAccount)
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(clientAccount),
                beforeSend: function (msg) {
                    disableFormSubmit(true, formSubmitBtn, formResetBtn);
                },
                success: function (response) {
                    linkClientAccountModal.modal('hide');
                    displayToaster('Request processed', successNote, 'success');
                    events.loadTableData();
                },
                error: function (response) {
                    console.log("Error response: " + response)
                    displayToaster('Request failed', null, 'error');
                },
                complete: function (data) {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        } else {
            displayToaster('Linking account failed', "Something went wrong linking account to client", 'warning');
        }
    },
    getAccountDetails: (accountNumber) => {
        if (!isNullOrUndefined(accountNumber)) {
            const successNote = 'Account details successfully retrieved';
            $.ajax({
                type: "GET",
                url: `/api/back-office/client/${clientId}/account/${accountNumber}/details`,
                success: function (response) {
                    if (!isNullOrUndefined(response)) {
                        accountNameInput.val(response.name);
                        accountTypeInput.val(response.accountType);
                        accountCurrencyInput.val(response.currency);
                        helpers.displayAccountDetail(true);
                        displayToaster('Request processed', successNote, 'success');
                    } else {
                        displayToaster('Request failed', "Something went wrong looking up account details", 'warning');
                        helpers.displayAccountDetail(false);
                    }
                },
                error: function (response) {
                    displayToaster('Lookup failed', "Please check account number", 'warning');
                    helpers.displayAccountDetail(false);
                }
            });
        } else {
            displayToaster('Lookup failed', "Something went wrong looking up account details", 'warning');
            helpers.displayAccountDetail(false);
        }
    }
}

const helpers = {
    getClientAccount: () => {
        return {
            name: accountNameInput.val(),
            clientId,
            accountType: accountTypeInput.val(),
            currency: accountCurrencyInput.val(),
            accountNumber: accountNumberInput.val(),
            defaultAccount: accountPrimaryCheckbox.prop("checked")
        }
    },
    displayAccountDetail: (shouldDisable) => {

        if (shouldDisable === true) {
            accountDetailsDiv.removeClass("d-none");
            formSubmitBtn.removeClass("d-none");
        } else {
            accountDetailsDiv.addClass("d-none");
            formSubmitBtn.addClass("d-none");
        }

    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.onClickEvents();
    setup.onFormSubmit();
    setup.loadData();
});
