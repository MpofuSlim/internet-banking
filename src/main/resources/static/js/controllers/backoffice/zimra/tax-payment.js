/**
 * ZIMRA Domestic Tax, back office (capturing the bank's own domestic tax).
 *
 * Modelled on client/utility-payment.js, cut down to what a maker does: pick one of the nominated
 * accounts, enter the amount, confirm, submit. There is no code for the maker to enter: the payment
 * waits for a second person, who approves it from the payment's own page.
 *
 * Config (from server): taxPaymentConfig.tin, accounts[] (the nominated accounts).
 */

let taxSourceAccountInput, taxAmountInput, taxConfirmSwitch, taxSubmitBtn, taxBackBtn;

const setup = {
    bindUI: () => {
        taxSourceAccountInput = $('#taxSourceAccountInput');
        taxAmountInput = $('#taxAmountInput');
        taxConfirmSwitch = $('#taxConfirmSwitch');
        taxSubmitBtn = $('#taxSubmitBtn');
        taxBackBtn = $('#taxBackBtn');
    },

    initializeComponents: () => {
        if (!$('#taxPaymentForm').length) return;

        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: events.submitPayment,
            onNextStep: function () {
                helper.populateSummary();
                helper.scrollToTop();
            },
            onPrevStep: function () {
                // A summary confirmed for one set of details must not survive an edit to them.
                taxConfirmSwitch.prop('checked', false);
                helper.scrollToTop();
            }
        }));

        $('#taxRetryBtn').on('click', events.backToPayment);
    }
};

const events = {
    submitPayment: () => {
        if (!areInputsValid(['#taxSourceAccountInput', '#taxAmountInput', '#taxConfirmSwitch'])
            || !taxConfirmSwitch.is(':checked')) {
            return;
        }

        var account = helper.getSelectedAccount();
        if (isNullOrUndefined(account)) return;

        disableFormSubmit(true, taxSubmitBtn);
        disableFormSubmit(true, taxBackBtn);
        helper.showProcessing();

        $.ajax({
            type: 'POST',
            url: '/api/back-office/zimra/payments/initiate',
            contentType: 'application/json; charset=utf-8',
            // The server stamps the payment type and takes the account number, currency and taxpayer
            // from its own records; only the choice of account and the amount are the maker's.
            data: JSON.stringify({
                beneficiaryAccount: taxPaymentConfig.tin,
                amount: taxAmountInput.val(),
                currency: account.currency,
                sourceAccountId: account.id
            }),
            success: function (response) {
                // "003" is the queue's answer for "captured, waiting for a second person".
                var queued = !isNullOrUndefined(response) && !isNullOrUndefined(response.resourceId)
                    && (response.responseCode === '003' || isSuccessfulResponse(response));
                if (queued) {
                    helper.showResult(true, 'Payment captured', 'It is now waiting for a second person to approve it.');
                    $('#taxViewBtn').attr('href', '/back-office/transactions/' + encodeURIComponent(response.resourceId));
                    toggleElementVisibility('taxViewBtn', true);
                    displayToaster('Request processed', 'The tax payment was captured for approval', 'success');
                } else {
                    helper.showResult(false, 'Payment not captured',
                        (response && response.responseDescription) || 'The payment could not be captured.');
                }
            },
            error: function (xhr) {
                helper.showResult(false, 'Payment not captured',
                    getSafeErrorMessage(xhr, 'The payment could not be captured. Check Transactions before trying again.'));
            },
            complete: function () {
                disableFormSubmit(false, taxSubmitBtn);
                disableFormSubmit(false, taxBackBtn);
            }
        });
    },

    backToPayment: () => {
        taxConfirmSwitch.prop('checked', false);
        toggleElementVisibility('taxResultDiv');
        toggleElementVisibility('taxPaymentForm', true);
    }
};

const helper = {
    getSelectedAccount: () => {
        var accountId = taxSourceAccountInput.val();
        return accounts.find(function (item) { return item.id === accountId; });
    },

    populateSummary: () => {
        var account = helper.getSelectedAccount();
        $('#taxSummaryAccount').text(account
            ? account.mask + ' - ' + account.currency + (account.name ? ' - ' + account.name : '') : '');
        $('#taxSummaryAmount').text(formatAmount(taxAmountInput.val(), account ? account.currency : ''));
    },

    showProcessing: () => {
        toggleElementVisibility('taxPaymentForm');
        toggleElementsVisibility(['taxSuccessImageDiv', 'taxErrorImageDiv', 'taxResultFooter', 'taxRetryBtn', 'taxViewBtn']);
        toggleElementsVisibility(['taxResultDiv', 'taxSpinnerDiv'], true);
        $('#taxResultHeader').text('Processing Request');
        $('#taxResultText').text('');
        helper.scrollToTop();
    },

    showResult: (success, header, message) => {
        var text = $('#taxResultText');
        toggleElementVisibility('taxSpinnerDiv');
        toggleElementVisibility(success ? 'taxSuccessImageDiv' : 'taxErrorImageDiv', true);
        $('#taxResultHeader').text(header);
        text.text(message);
        manageElementClass(text, 'text-danger', !success);
        toggleElementVisibility('taxResultFooter', !success);
        toggleElementVisibility('taxRetryBtn', !success);
    },

    scrollToTop: () => {
        window.scrollTo({ top: 0, behavior: 'smooth' });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeComponents();
});
