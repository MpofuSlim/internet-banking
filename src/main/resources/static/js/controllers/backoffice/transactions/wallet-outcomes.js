/**
 * Back Office Unconfirmed Payments — the queue of bank<->wallet transfers held because one leg has no known
 * outcome, of utility payments the provider never confirmed and of transfers the bank or the wallet platform
 * was sent and never answered, and the settle modal that closes each one. The server says which state a row is
 * in (row.state); this file only words it.
 */

// A transfer sent as one request and confirmed by hand is recorded as any successful one is; for an RTGS that
// includes telling the receiving bank.
const transferPaidEffect = (row) => row.extendedType === 'RTGS'
    ? 'The transfer will be marked successful and the receiving bank will be notified, as for any RTGS payment.'
    : 'The transfer will be marked successful.';

// A batch line paid from the batch's single debit was paid for — into the bank's pool — whether or not the
// bank then paid it out. Telling an officer "nothing moved" about it would leave that money where it is.
// The server says (row.bankRefundAutomatic) whether such a line's share of the batch debit is handed back by
// itself; telling an officer "by hand" about a refund that is already on its way is how one gets made twice.
const batchLineRefund = (row) => row.bankRefundAutomatic
    ? 'It was paid from a batch debit, so its share of that debit will be refunded to the paying account automatically.'
    : 'It was paid from a batch debit, so the customer is owed a refund of this line, which must be made by hand.';
const transferDeclinedEffect = (row) => row.bulkDebit
    ? 'The transfer will be marked failed. ' + batchLineRefund(row)
    : 'The transfer will be marked failed. Nothing moved, so there is nothing to refund.';

// What the officer checks, and what each answer does, per held state. Keys are HeldWalletState names.
const SETTLE_WORDING = {
    BANK_DEBIT_UNCONFIRMED: {
        source: 'the bank\'s records',
        guidance: 'The bank debit was sent, but the bank never answered, so the wallet has not been credited. '
            + 'Check the bank\'s records for this debit — it will not be sent again.',
        paid: {label: 'The bank account was debited', effect: 'The wallet credit will be sent now, once.'},
        declined: {
            label: 'The bank account was not debited',
            effect: 'The transfer will be marked failed. Nothing moved, so there is nothing to refund.'
        }
    },
    WALLET_CREDIT_UNCONFIRMED: {
        source: 'the wallet platform',
        guidance: 'The bank account was debited, but the wallet platform never confirmed crediting the wallet. '
            + 'Check the wallet platform for this transfer.',
        paid: {label: 'The wallet was credited', effect: 'The transfer will be marked successful.'},
        declined: {
            label: 'The wallet was not credited',
            effect: (row) => row.bulkDebit
                ? 'The transfer will be marked failed. ' + batchLineRefund(row)
                : 'The transfer will be marked failed and the bank debit will be refunded automatically.'
        }
    },
    WALLET_DEBIT_UNCONFIRMED: {
        source: 'the wallet platform',
        guidance: 'The wallet platform never confirmed debiting the wallet, so the bank credit has not been sent. '
            + 'Check the wallet platform for this transfer.',
        paid: {label: 'The wallet was debited', effect: 'The bank credit will be sent now, once.'},
        declined: {
            label: 'The wallet was not debited',
            effect: 'The transfer will be marked failed. Nothing moved, so there is nothing to refund.'
        }
    },
    BANK_CREDIT_UNCONFIRMED: {
        source: 'the bank\'s records',
        guidance: 'The wallet was debited and the bank credit was sent, but the bank never answered. '
            + 'Check the bank\'s records for this credit — it will not be sent again.',
        paid: {label: 'The bank account was credited', effect: 'The transfer will be marked successful.'},
        declined: {
            label: 'The bank account was not credited',
            // The server says whether this line's wallet debit is given back automatically (the switch is
            // on and it is not a batch line). Telling an officer "by hand" about a refund that is already
            // on its way is how a customer gets refunded twice.
            effect: (row) => row.walletRefundAutomatic
                ? 'The transfer will be marked failed and the wallet debit will be refunded automatically.'
                : 'The transfer will be marked failed. The wallet was debited, so the customer is owed a refund, which must be made by hand.'
        }
    },
    BANK_TRANSFER_UNCONFIRMED: {
        source: 'the bank\'s records',
        guidance: 'The transfer was sent to the bank, but the bank never answered, so it may or may not have gone '
            + 'through. Check the bank\'s records for this transfer — it will not be sent again.',
        paid: {label: 'The bank carried out the transfer', effect: transferPaidEffect},
        declined: {label: 'The bank did not carry out the transfer', effect: transferDeclinedEffect}
    },
    WALLET_TRANSFER_UNCONFIRMED: {
        source: 'the wallet platform',
        guidance: 'The transfer was sent to the wallet platform, which never answered, so it may or may not have '
            + 'gone through. Check the wallet platform for this transfer — it will not be sent again.',
        paid: {label: 'The wallet platform carried out the transfer', effect: transferPaidEffect},
        declined: {label: 'The wallet platform did not carry out the transfer', effect: transferDeclinedEffect}
    },
    UTILITY_PAYMENT_UNCONFIRMED: {
        source: 'the provider\'s records',
        guidance: 'The provider never confirmed this payment, and the customer\'s account may already have been '
            + 'debited. Check utility-aggregator or the provider for this payment — it will not be sent again.',
        paid: {label: 'The provider received the payment', effect: 'The payment will be marked successful.'},
        declined: {
            label: 'The provider did not receive the payment',
            effect: 'The payment will be marked failed. Nothing is refunded automatically: if the customer\'s '
                + 'account was debited, the refund must be made by hand.'
        }
    }
};

// Humanised transfer types; anything else falls back to the enum with its underscores replaced. A utility
// payment is named by its provider, as the customer's receipt names it.
const TYPE_LABELS = {
    BANK_TO_WALLET: 'Bank to wallet', WALLET_TO_BANK: 'Wallet to bank',
    INTERNAL: 'Internal transfer', OWN_ACCOUNT: 'Own account transfer', RTGS: 'RTGS'
};
const typeLabel = (row) => {
    const provider = (row.provider || '').toUpperCase();
    if (provider === 'ZIMRA') {
        return row.providerProduct === 'DOMESTIC_TAX' ? 'ZIMRA domestic tax' : 'ZIMRA customs duty';
    }
    if (provider === 'ECONET' || provider === 'NETONE') {
        return 'Airtime (' + row.provider + ')';
    }
    if (row.provider) {
        return 'Payment (' + row.provider + ')';
    }
    return row.extendedType ? (TYPE_LABELS[row.extendedType] || row.extendedType.replaceAll('_', ' ')) : '-';
};

let walletOutcomeTable;
let settleRow = null;
let settleForm, settleModal, settleSubmitBtn, settleCancelBtn, settleReasonInput, settleVerifiedInput;

const setup = {
    bindUI: () => {
        settleForm = $('#settleForm');
        settleModal = $('#settleModal');
        settleSubmitBtn = $('#settleSubmitBtn');
        settleCancelBtn = $('#settleCancelBtn');
        settleReasonInput = $('#settleReasonInput');
        settleVerifiedInput = $('#settleVerifiedInput');
    },
    bindEvents: () => {
        $('#walletOutcomeDataTable').on('click', '.js-settle-btn', function () {
            const row = walletOutcomeTable.row($(this).closest('tr')).data();
            if (!isNullOrUndefined(row)) {
                events.openSettleModal(row);
            }
        });

        // The attestation is to the answer chosen: changing the answer un-ticks it and rewords it.
        $('input[name="settleVerdict"]').on('change', function () {
            settleVerifiedInput.prop('checked', false);
            events.wordAttestation();
        });

        settleForm.on('submit', function (e) {
            e.preventDefault();
            if (e.target.checkValidity()) {
                events.settle();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');

        const columns = [
            {
                data: 'heldSince',
                render: (data) => data ? moment(data).format('DD MMM YYYY HH:mm') : '-'
            },
            {
                data: 'clientName',
                render: (data) => escapeHtml(data || '-')
            },
            {
                data: 'reference',
                render: (data) => escapeHtml(data || '-')
            },
            {
                data: 'extendedType',
                render: (data, type, row) => escapeHtml(typeLabel(row))
            },
            {
                data: 'beneficiaryAccount',
                render: (data) => escapeHtml(data || '-')
            },
            {
                data: 'amount',
                render: (data, type, row) => formatAmount(row.amount, row.currency)
            },
            {
                data: 'stateLabel',
                render: (data) => '<span class="badge bg-soft-warning text-warning">'
                    + '<span class="legend-indicator bg-warning"></span>' + escapeHtml(data || '-') + '</span>'
            },
            {data: 'enquiryAttempts', defaultContent: '0'},
            {
                data: 'id',
                // The enquiry job may still find the answer; the server refuses a hand settle until it stops.
                render: (data, type, row) => row.checkingAutomatically
                    ? '<span class="badge bg-soft-secondary text-secondary">Checking automatically</span>'
                    : '<button type="button" class="btn btn-soft-warning btn-sm js-settle-btn">'
                    + '<i class="bi-check2-square me-1"></i>Settle</button>'
            }
        ];

        walletOutcomeTable = initServerSideDataTable(
            '#walletOutcomeDataTable',
            '/api/back-office/transactions/wallet-outcomes',
            columns,
            {
                ordering: false,
                searching: false,
                pagination: 'datatablePagination',
                info: {
                    totalQty: '#datatableWithPaginationInfoTotalQty'
                },
                language: {
                    emptyTable: '<div class="text-center p-4">'
                        + '<img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">'
                        + '<img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">'
                        + '<p class="mb-0">No payments are awaiting an outcome.</p></div>',
                    processing: '<div class="spinner-border text-primary" role="status"><span class="visually-hidden">Loading...</span></div>'
                }
            }
        );
    }
};

const events = {
    openSettleModal: (row) => {
        const wording = SETTLE_WORDING[row.state];
        if (isNullOrUndefined(wording)) {
            displayToaster('Request failed', 'This payment is no longer awaiting an outcome', 'error');
            walletOutcomeTable.ajax.reload(null, false);
            return;
        }
        settleRow = row;

        settleForm.removeClass('was-validated');
        settleForm[0].reset();
        $('#settleSummary').text((row.reference || '-') + ' — ' + formatAmount(row.amount, row.currency));
        $('#settleClient').text((row.clientName || '-') + ', ' + typeLabel(row)
            + (row.provider ? ', biller account ' : ', beneficiary account ') + (row.beneficiaryAccount || '-'));
        $('#settleState').text(row.stateLabel);
        $('#settleGuidance').text(wording.guidance);
        $('#settleVerdictPaidLabel').text(wording.paid.label);
        $('#settleVerdictDeclinedLabel').text(wording.declined.label);
        events.wordAttestation();

        settleModal.modal('show');
    },

    // Names where the officer checked and, once an answer is chosen, what that answer will do.
    wordAttestation: () => {
        const wording = SETTLE_WORDING[settleRow.state];
        const verdict = $('input[name="settleVerdict"]:checked').val();
        let text = 'I have checked ' + wording.source + ' for this payment.';
        if (verdict === 'PAID' || verdict === 'DECLINED') {
            const choice = verdict === 'PAID' ? wording.paid : wording.declined;
            const effect = typeof choice.effect === 'function' ? choice.effect(settleRow) : choice.effect;
            text = 'I have checked ' + wording.source + ': ' + choice.label.charAt(0).toLowerCase()
                + choice.label.slice(1) + '. ' + effect;
            // A standing order moved on when this payment was held. Settled as not paid, nothing pays it again.
            if (verdict === 'DECLINED' && settleRow.standingOrder) {
                text += ' This is a standing order payment: it will not be tried again, so the customer must be told.';
            }
        }
        $('#settleVerifiedLabel').text(text);
    },

    settle: () => {
        const settleData = {
            verdict: $('input[name="settleVerdict"]:checked').val(),
            reason: settleReasonInput.val().trim(),
            verified: settleVerifiedInput.is(':checked'),
            // What the officer was shown and checked: the server refuses if the payment has moved on since.
            expectedState: settleRow.state
        };

        disableFormSubmit(true, settleSubmitBtn);
        disableFormSubmit(true, settleCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/transactions/wallet-outcomes/' + encodeURIComponent(settleRow.id) + '/settle',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(settleData),
            success: function (response) {
                settleModal.modal('hide');
                // A confirmed first leg sends the second at once, so the answer here can be about that second
                // leg: which one depends on what the officer was asked.
                const bankDebitConfirmed = settleData.expectedState === 'BANK_DEBIT_UNCONFIRMED';
                if (!isNullOrUndefined(response) && !isNullOrUndefined(response.state) && bankDebitConfirmed) {
                    // The wallet credit got no final answer: the transfer stays in the queue, now awaiting the wallet.
                    displayToaster('Wallet credit not confirmed',
                        'The bank debit is recorded and the wallet credit was sent, but the wallet platform did not '
                        + 'confirm it. ' + (response.checkingAutomatically
                            ? 'It is now being checked automatically.'
                            : 'Check the wallet platform and settle the transfer again.'), 'warning');
                } else if (!isNullOrUndefined(response) && !isNullOrUndefined(response.state)) {
                    // A confirmed wallet debit sends the bank credit at once; when the bank does not answer, the
                    // transfer stays in the queue, now awaiting the bank.
                    displayToaster('Bank credit not confirmed',
                        'The wallet debit is recorded and the bank credit was sent, but the bank did not answer. '
                        + 'Check the bank\'s records and settle the transfer again.', 'warning');
                } else if (!isNullOrUndefined(response) && settleData.verdict === 'PAID'
                    && response.responseCode !== '000' && bankDebitConfirmed) {
                    // A confirmed bank debit whose wallet credit the wallet platform declined: settled, but not paid.
                    // "owed" only where the answer shows the wallet was not credited: a refund on top of a credit
                    // that did land pays twice (response.refundToCheckFirst).
                    displayToaster('Wallet credit declined', response.bankRefundAutomatic
                        ? 'The wallet platform declined the credit. The bank debit will be refunded automatically.'
                        : response.refundToCheckFirst
                            ? 'The wallet platform declined the credit with an answer that does not show whether the '
                            + 'wallet was credited. Nothing is refunded automatically. Check the wallet platform\'s '
                            + 'records, and refund by hand only if the wallet was not credited.'
                            : 'The wallet platform declined the credit. The bank account was debited, so the customer is '
                            + 'owed a refund, which must be made by hand.', 'warning');
                } else if (!isNullOrUndefined(response) && settleData.verdict === 'PAID'
                    && response.responseCode !== '000') {
                    // A confirmed wallet debit whose resumed bank credit the bank declined: settled, but not paid.
                    displayToaster('Bank credit declined', response.walletRefundAutomatic
                        ? 'The bank declined the credit. The wallet debit will be refunded automatically.'
                        : response.refundToCheckFirst
                            ? 'The bank declined the credit with an answer that does not show whether the account was '
                            + 'credited. Nothing is refunded automatically. Check the bank\'s records, and refund by '
                            + 'hand only if the account was not credited.'
                            : 'The bank declined the credit. The wallet was debited, so the customer is owed a refund, '
                            + 'which must be made by hand.', 'warning');
                } else {
                    displayToaster('Payment settled', 'The payment has been settled', 'success');
                }
                walletOutcomeTable.ajax.reload(null, false);
            },
            error: function (xhr) {
                settleModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to settle the payment');
                displayToaster('Settle Failed', message, 'error');
                walletOutcomeTable.ajax.reload(null, false);
            },
            complete: function () {
                disableFormSubmit(false, settleSubmitBtn);
                disableFormSubmit(false, settleCancelBtn);
            }
        });
    }
};

$(document).ready(function () {
    initializeCsrf();
    setup.bindUI();
    setup.bindEvents();
    setup.initializeComponents();
});
