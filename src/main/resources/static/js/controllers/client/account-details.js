let accountDateOpenedDiv, accountBranchDiv, accountTypeDiv, accountStatusDiv, accountProductDiv,
    accountMinimumBalanceDiv, accountLastCreditAmountDiv, accountLastDebitAmountDiv,
    accountLastCreditDateDiv, accountLastDebitDateDiv;

const setup = {
    bindUI: () => {
        accountDateOpenedDiv = $('#accountDateOpenedDiv');
        accountBranchDiv = $('#accountBranchDiv');
        accountTypeDiv = $('#accountTypeDiv');
        accountStatusDiv = $('#accountStatusDiv');
        accountProductDiv = $('#accountProductDiv');
        accountMinimumBalanceDiv = $('#accountMinimumBalanceDiv');
        accountLastCreditAmountDiv = $('#accountLastCreditAmountDiv');
        accountLastDebitAmountDiv = $('#accountLastDebitAmountDiv');
        accountLastCreditDateDiv = $('#accountLastCreditDateDiv');
        accountLastDebitDateDiv = $('#accountLastDebitDateDiv');
    },
    loadAccountDetails: () => {
        events.getAccountDetails();
    }
}

const events = {
    getAccountDetails: () => {
        let url = `/api/client/${clientId}/account/${accountId}/details`;

        $.ajax({
            type: "GET",
            url: url,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    accountDateOpenedDiv.text(getDisplayText(response.accountOpenedDate));
                    accountBranchDiv.text(getDisplayText(response.branchName));
                    accountTypeDiv.text(getDisplayText(response.accountType));
                    accountStatusDiv.text(getDisplayText(response.accountStatus));
                    accountProductDiv.text(getDisplayText(response.productId));
                    // Currency is rendered server-side (#accountCurrencyValue); read it so amounts
                    // show the account's real currency instead of formatAmount's '$' fallback.
                    const accountCurrency = $('#accountCurrencyValue').text().trim();
                    const currencyArg = accountCurrency ? accountCurrency + ' ' : undefined;
                    accountMinimumBalanceDiv.text(formatAmount(response.minimumBalance, currencyArg));
                    accountLastCreditAmountDiv.text(formatAmount(response.lastCreditAmount, currencyArg));
                    accountLastDebitAmountDiv.text(formatAmount(response.lastDebitAmount, currencyArg));
                    accountLastCreditDateDiv.text(formatDate(response.lastCreditDate));
                    accountLastDebitDateDiv.text(formatDate(response.lastDebitDate));
                } else {
                    helper.getAccountDetailsError();
                }
            },
            error: function () {
                helper.getAccountDetailsError();
            }
        });
    }
}

const helper = {
    getAccountDetailsError: () => {
        displayToaster('Failed to get details', "Please try again later or contact support if it" +
            " continues", 'warning')
    }
}


$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.loadAccountDetails();
});
