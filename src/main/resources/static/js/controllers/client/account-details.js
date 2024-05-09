let accountDateOpenedDiv, accountBranchDiv, accountTypeDiv, accountStatusDiv, accountProductDiv,
    accountMinimumBalanceDiv;

const setup = {
    bindUI: () => {
        accountDateOpenedDiv = $('#accountDateOpenedDiv');
        accountBranchDiv = $('#accountBranchDiv');
        accountTypeDiv = $('#accountTypeDiv');
        accountStatusDiv = $('#accountStatusDiv');
        accountProductDiv = $('#accountProductDiv');
        accountMinimumBalanceDiv = $('#accountMinimumBalanceDiv');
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
    setup.loadAccountDetails();
});
