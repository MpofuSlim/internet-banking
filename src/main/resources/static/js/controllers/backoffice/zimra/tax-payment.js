/**
 * Pay Bank ZIMRA Tax (back office capturing the bank's own domestic tax).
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
        events.loadOpenPayments();
    }
};

const events = {
    loadOpenPayments: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/bank-tax/payments/open',
            success: function (payments) {
                if (isNullOrUndefined(payments) || payments.length === 0) return;

                var list = $('#openPaymentsList');
                list.empty();
                payments.forEach(function (payment) {
                    var status = String(payment.status || '').replaceAll('_', ' ');
                    list.append('<li class="mb-1"><a class="link text-dark" href="/back-office/bank-tax/payments/'
                        + encodeURIComponent(payment.id) + '">'
                        + escapeHtml(formatAmount(payment.amount, payment.currency)) + '</a> - '
                        + escapeHtml(status) + ' - captured '
                        + escapeHtml(moment(payment.created).format("DD MMM YYYY HH:mm"))
                        + (payment.initiatorName ? ' by ' + escapeHtml(payment.initiatorName) : '') + '</li>');
                });
                toggleElementVisibility('openPaymentsAlert', true);
            },
            error: function (xhr) {
                // The list is a safeguard, so its failure is said out loud rather than read as "none".
                displayToaster('Request failed',
                    getSafeErrorMessage(xhr, 'Payments in progress could not be loaded. Check the payments list before capturing.'),
                    'error');
            }
        });
    },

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
            url: '/api/back-office/bank-tax/payments/initiate',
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
                    $('#taxViewBtn').attr('href', '/back-office/bank-tax/payments/' + encodeURIComponent(response.resourceId));
                    toggleElementVisibility('taxViewBtn', true);
                    displayToaster('Request processed', 'The tax payment was captured for approval', 'success');
                } else {
                    helper.showResult(false, 'Payment not captured',
                        (response && response.responseDescription) || 'The payment could not be captured.');
                }
            },
            error: function (xhr) {
                helper.showResult(false, 'Payment not captured',
                    getSafeErrorMessage(xhr, 'The payment could not be captured. Check the payments list before trying again.'));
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
        events.loadOpenPayments();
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
        manageElementClass(text, 'text-primary', success);
        manageElementClass(text, 'text-danger', !success);
        toggleElementVisibility('taxResultFooter', true);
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
