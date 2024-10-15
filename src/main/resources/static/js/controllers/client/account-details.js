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
                    accountMinimumBalanceDiv.text(formatAmount(response.minimumBalance));
                    accountLastCreditAmountDiv.text(formatAmount(response.lastCreditAmount));
                    accountLastDebitAmountDiv.text(formatAmount(response.lastDebitAmount));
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
