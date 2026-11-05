/**
 * Back Office Unconfirmed Wallet Transfers — the queue of bank<->wallet transfers held because one leg has no
 * known outcome, and the settle modal that closes each one. The server says which state a row is in
 * (row.state); this file only words it.
 */

// What the officer checks, and what each answer does, per held state. Keys are HeldWalletState names.
const SETTLE_WORDING = {
    WALLET_CREDIT_UNCONFIRMED: {
        source: 'the wallet platform',
        guidance: 'The bank account was debited, but the wallet platform never confirmed crediting the wallet. '
            + 'Check the wallet platform for this transfer.',
        paid: {label: 'The wallet was credited', effect: 'The transfer will be marked successful.'},
        declined: {
            label: 'The wallet was not credited',
            effect: (row) => row.bulkDebit
                ? 'The transfer will be marked failed. It was paid from a batch debit, so the bank debit must be refunded by hand.'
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
            effect: 'The transfer will be marked failed. The wallet was debited, so the customer is owed a refund, which must be made by hand.'
        }
    }
};

// Humanised transfer types; anything else falls back to the enum with its underscores replaced.
const TYPE_LABELS = {BANK_TO_WALLET: 'Bank to wallet', WALLET_TO_BANK: 'Wallet to bank'};
const typeLabel = (type) => type ? (TYPE_LABELS[type] || type.replaceAll('_', ' ')) : '-';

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
                render: (data) => escapeHtml(typeLabel(data))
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
                render: () => '<button type="button" class="btn btn-soft-warning btn-sm js-settle-btn">'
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
                        + '<p class="mb-0">No transfers are awaiting an outcome.</p></div>',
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
            displayToaster('Request failed', 'This transfer is no longer awaiting an outcome', 'error');
            walletOutcomeTable.ajax.reload(null, false);
            return;
        }
        settleRow = row;

        settleForm.removeClass('was-validated');
        settleForm[0].reset();
        $('#settleSummary').text((row.reference || '-') + ' — ' + formatAmount(row.amount, row.currency));
        $('#settleClient').text((row.clientName || '-') + ', ' + typeLabel(row.extendedType)
            + ', beneficiary account ' + (row.beneficiaryAccount || '-'));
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
        let text = 'I have checked ' + wording.source + ' for this transfer.';
        if (verdict === 'PAID' || verdict === 'DECLINED') {
            const choice = verdict === 'PAID' ? wording.paid : wording.declined;
            const effect = typeof choice.effect === 'function' ? choice.effect(settleRow) : choice.effect;
            text = 'I have checked ' + wording.source + ': ' + choice.label.charAt(0).toLowerCase()
                + choice.label.slice(1) + '. ' + effect;
        }
        $('#settleVerifiedLabel').text(text);
    },

    settle: () => {
        const settleData = {
            verdict: $('input[name="settleVerdict"]:checked').val(),
            reason: settleReasonInput.val().trim(),
            verified: settleVerifiedInput.is(':checked')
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
                // A confirmed wallet debit sends the bank credit at once; when the bank does not answer, the
                // transfer stays in the queue, now awaiting the bank.
                if (!isNullOrUndefined(response) && !isNullOrUndefined(response.state)) {
                    displayToaster('Bank credit not confirmed',
                        'The wallet debit is recorded and the bank credit was sent, but the bank did not answer. '
                        + 'Check the bank\'s records and settle the transfer again.', 'warning');
                } else {
                    displayToaster('Transfer settled', 'The transfer has been settled', 'success');
                }
                walletOutcomeTable.ajax.reload(null, false);
            },
            error: function (xhr) {
                settleModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to settle the transfer');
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
