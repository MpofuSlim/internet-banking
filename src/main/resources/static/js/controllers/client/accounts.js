const setup = {
    bindUI: () => {
    },
    onClickEvents: () => {
        $(document).on('click', '.refresh-balance', function () {
            const buttonId = $(this).attr('id');
            const accountId = buttonId.substring(0, buttonId.indexOf('-refresh-balance'));
            events.getAccountBalance(accountId, false)
        });
    },
    loadAccountBalances: () => {
        clientAccounts.forEach(function (account) {
            events.getAccountBalance(account.id)
        });
    }
}

const events = {
    getAccountBalance: (accountId, initialLoad = true) => {
        if (!isNullOrUndefined(accountId)) {

            //bind ui for elements linked to accountId
            let ledgerBalanceSpinner = `${accountId}-ledger-balance-spinner`;
            let availableBalanceSpinner = `${accountId}-available-balance-spinner`;
            let ledgerBalanceDisplay = `${accountId}-ledger-balance-display`;
            let availableBalanceDisplay = `${accountId}-available-balance-display`;
            let refreshBalance = `${accountId}-refresh-balance`;
            let refreshBalanceSpinner = `${accountId}-refresh-balance-spinner`;
            let balanceDateText = `${accountId}-balance-date-text`;

            toggleElementsVisibility([ledgerBalanceSpinner, availableBalanceSpinner, refreshBalanceSpinner], true);
            toggleElementsVisibility([ledgerBalanceDisplay, availableBalanceDisplay, refreshBalance]);

            //get balance
            $.ajax({
                type: "GET",
                url: `/api/client/${clientId}/account/${accountId}/balance`,
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        $(`#${ledgerBalanceDisplay}`).text(`${formatAmount(response.balance.ledgerBalance, response.balance.currency + ' ')}`);
                        $(`#${availableBalanceDisplay}`).text(`${formatAmount(response.balance.availableBalance, response.balance.currency + ' ')}`);
                        $(`#${balanceDateText}`).text(`${moment(response.balance.balanceAsAt).format("DD MMM YYYY HH:mm")}`);

                        if (!initialLoad) {
                            displayToaster('Request processed', "Latest account balance retrieved", 'success');
                        }
                    } else {
                        helper.getAccountBalanceError();
                    }
                },
                error: function (response) {
                    helper.getAccountBalanceError();
                },
                complete: function () {
                    toggleElementsVisibility([ledgerBalanceSpinner, availableBalanceSpinner, refreshBalanceSpinner]);
                    toggleElementsVisibility([ledgerBalanceDisplay, availableBalanceDisplay, refreshBalance], true);
                }
            });
        } else {
            helper.getAccountBalanceError();
        }
    }
}

const helper = {
    getAccountBalanceError: () => {
        displayToaster('Failed to get balance', "Please try again later or contact support if it" +
            " continues", 'warning')
    },
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.onClickEvents();
    setup.loadAccountBalances()
});
