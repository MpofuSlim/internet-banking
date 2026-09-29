let clientAccountsDataTable;
// Held so a reload can swap rows on the existing table rather than initialising a second one.
let clientAccountsDataTableInstance;
let linkAccountForm, linkClientAccountModal, formResetBtn, formSubmitBtn;
let accountIdInput, accountNumberInput, accountNameInput, accountMobileNumberInput, accountTypeInput,
    accountCurrencyInput, accountPrimaryCheckbox, accountReadOnlyCheckbox;
let accountDetailsDiv;

const setup = {
    bindUI: () => {
        linkClientAccountModal = $('#linkClientAccountModal');
        linkAccountForm = $('#linkAccountForm');
        accountDetailsDiv = $('#accountDetails');
        accountIdInput = $('#accountId');
        accountNumberInput = $('#accountNumber');
        accountNameInput = $('#accountName');
        accountMobileNumberInput = $('#accountMobileNumber');
        accountTypeInput = $('#accountType');
        accountPrimaryCheckbox = $('#accountPrimary');
        accountReadOnlyCheckbox = $('#accountReadOnly');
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

            if (!isNullOrUndefined(accountIdInput.val())) {
                events.getAccountDetails(accountIdInput.val())
            } else {
                displayToaster('Request failed', "Account Number or Wallet Msisdn is required", 'warning');
            }

        });

        $(document).on('click', '.unlink-account', function (e) {
            e.preventDefault();
            const accountId = $(this).data('account-id');
            confirmationPrompt(() => events.unlinkAccount(accountId), 'Unlink account',
                'Unlink this account from the client? They will no longer be able to transact on it until it is re-linked.');
        });
    },
    accountModalEvents: () => {
        linkClientAccountModal.on('hidden.bs.modal', function (e) {
            accountIdInput.val('');
            helpers.displayAccountDetail(false);
        })
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/back-office/accounts/client/${clientId}`,
            success: function (response) {
                if (!isNullOrUndefined(response)) {

                    // Linking and unlinking both call back in here. Re-running init on a table that
                    // already has an instance appends a SECOND set of pagination controls (and a
                    // third, and a fourth) while getItem(0) keeps pointing at the original, so the
                    // export buttons and column filters silently bind to a stale table. Swap the rows
                    // instead — the same "reload data, never re-init" the corporates table uses.
                    if (clientAccountsDataTableInstance) {
                        clientAccountsDataTableInstance.clear().rows.add(response).draw(false);
                        return;
                    }

                    // Shared by the corporate and individual landings; only a corporate registers accounts
                    // for ZIMRA domestic tax, so that column is built in conditionally (the template sets
                    // showZimraColumn) and the non-orderable columns (Linked, as before, and the Actions
                    // buttons) are addressed from the END so the index holds for both shapes.
                    const columns = [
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
                            "data": "accountType"
                        },
                        {
                            "data": "readOnlyAccount",
                            fnCreatedCell: function (nTd, sData, oData) {
                                let displaySpan = oData.readOnlyAccount === true ?
                                    '<span class="badge bg-soft-secondary text-secondary">READ-ONLY</span>'
                                    : '<span class="badge bg-soft-success text-success">FULL-ACCESS</span>';

                                $(nTd).html(displaySpan);
                            }
                        }
                    ];
                    if (typeof showZimraColumn !== 'undefined' && showZimraColumn) {
                        columns.push({
                            "data": "zimraTaxAccount",
                            fnCreatedCell: function (nTd, sData, oData) {
                                let displaySpan = oData.zimraTaxAccount === true ?
                                    '<span class="badge bg-soft-success text-success">REGISTERED</span>'
                                    : '<span class="badge bg-soft-secondary text-secondary">NOT REGISTERED</span>';

                                $(nTd).html(displaySpan);
                            }
                        });
                    }
                    columns.push(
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
                                $(nTd).html(
                                    `<button class="btn btn-soft-danger btn-sm unlink-account" data-account-id="${oData.id}">
                                        <i class="bi-x-octagon"></i> Unlink
                                    </button>`
                                );
                            }
                        }
                    );

                    const customOptions = {
                        data: response,
                        pagination: "datatablePagination",
                        "info": {
                            "totalQty": "#datatablePaginationTotalQty"
                        },
                        "columnDefs": [{
                            "targets": [columns.length - 2, columns.length - 1],
                            "orderable": false
                        }],
                        columns: columns
                    };
                    const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                    HSCore.components.HSDatatables.init($('#clientAccountsDataTable'), dataTableOptions);

                    const datatable = HSCore.components.HSDatatables.getItem(0)
                    clientAccountsDataTableInstance = datatable;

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
        // The capture endpoint, not the old direct link: which accounts a client's users can see
        // and pay from waits for a second officer.
        let URL = `/api/back-office/onboarding/client/${clientId}/account`;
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
                    displayChangeOutcome(response, successNote);
                    events.loadTableData();
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to link account.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (data) {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        } else {
            displayToaster('Linking account failed', "Something went wrong linking account to client", 'warning');
        }
    },
    getAccountDetails: (accountId) => {
        if (!isNullOrUndefined(accountId)) {
            const successNote = 'Account details successfully retrieved';
            $.ajax({
                type: "GET",
                url: `/api/back-office/accounts/${accountId}/details?clientId=${clientId}`,
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        const fullName = [response.firstName, response.lastName].filter(Boolean).join(' ').trim();
                        accountNameInput.val(fullName);
                        accountTypeInput.val(response.type);
                        accountCurrencyInput.val(response.currency);
                        accountNumberInput.val(response.accountNumber);
                        accountMobileNumberInput.val(response.mobileNumber);
                        helpers.displayAccountDetail(true);

                        if ("WALLET" === response.accountType) {
                            toggleElementVisibility('accountNumberDiv', true);
                        }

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
    },
    unlinkAccount: (accountId) => {
        $.ajax({
            type: 'DELETE',
            url: `/api/back-office/accounts/client/${clientId}/account/${accountId}`,
            success: function (response) {
                displayChangeOutcome(response, 'Account unlinked successfully');
                events.loadTableData();
            },
            error: function (xhr) {
                if (xhr.status === 404) {
                    displayToaster('Error', 'Account not found', 'error');
                } else if (xhr.status === 400) {
                    const message = getSafeErrorMessage(xhr, 'Failed to unlink account');
                    displayToaster('Error', message, 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Error', getSafeErrorMessage(xhr,
                            'Failed to unlink account. Please try again.'), 'error');
                }
            }
        });
    }
}

const helpers = {
    getClientAccount: () => {
        return {
            clientId,
            name: accountNameInput.val(),
            accountType: accountTypeInput.val(),
            mobileNumber: accountMobileNumberInput.val(),
            currency: accountCurrencyInput.val(),
            accountNumber: accountNumberInput.val(),
            defaultAccount: accountPrimaryCheckbox.prop("checked"),
            readOnlyAccount: accountReadOnlyCheckbox.prop("checked")
        }
    },
    displayAccountDetail: (shouldDisable) => {

        toggleElementsVisibility(['accountDetails', 'formSubmitBtn'], shouldDisable === true);
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.accountModalEvents();
    setup.onClickEvents();
    setup.onFormSubmit();
    setup.loadData();
});
