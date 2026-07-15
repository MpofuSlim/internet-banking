let transactionDataTableInstance;

const setup = {
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        const columns = [
            {
                data: "created",
                fnCreatedCell: function (nTd, sData, oData) {
                    // Date on top, the reference beneath it in muted text — the search box invites you to
                    // search BY reference, so you should be able to SEE it without opening the transaction.
                    var date = moment(oData.created).format("DD MMM YYYY HH:mm");
                    // Desktop table only (d-none d-md-block): on mobile the card view already gives every
                    // field its own labelled row, so a reference tucked under the date just wraps and crowds.
                    var ref = oData.reference
                        ? '<small class="d-none d-md-block text-muted">' + escapeHtml(oData.reference) + '</small>'
                        : '';
                    $(nTd).html('<span class="d-block text-nowrap">' + date + '</span>' + ref);
                }
            },
            {
                data: "sourceAccount"
            },
            {
                data: "type",
                render: function (data, type, row) {
                    var label;
                    if (data === 'UTILITY' && (row.provider === 'Econet' || row.provider === 'NetOne')) {
                        label = 'Airtime Purchase';
                    } else if (data === 'UTILITY' && row.provider === 'ZIMRA') {
                        label = row.providerProduct === 'DOMESTIC_TAX' ? 'ZIMRA Domestic Tax' : 'ZIMRA Customs Duty';
                    } else {
                        label = formatTransactionType(row.extendedType, data);
                    }
                    if (row.standingOrderId) {
                        // Recurring transactions get a light repeat icon rather than a text
                        // badge, so it flags the origin without crowding/wrapping the type.
                        label += ' <i class="bi-arrow-repeat text-info ms-1" title="Standing order" aria-label="Standing order"></i>';
                    }
                    return label;
                }
            },
            {
                data: "beneficiaryName",
                fnCreatedCell: function (nTd, sData, oData) {
                    // ZIPIT carries no beneficiary name — the destination bank owns the account holder —
                    // so fall back to the account number, the beneficiary identifier we do hold, rather
                    // than leaving the cell blank. UTILITY shows the provider.
                    var primary = oData.type === 'UTILITY'
                        ? oData.provider
                        : (oData.beneficiaryName || oData.beneficiaryAccount);
                    // The destination bank as a muted second line where we hold it (ZIPIT/RTGS) — the
                    // context that tells one bare "500007596876" from another.
                    // Desktop table only — see the reference note above. On mobile the account alone is the
                    // Beneficiary card value; the bank would wrap in the narrow value column.
                    var bank = oData.type !== 'UTILITY' && oData.beneficiaryBankName
                        ? '<small class="d-none d-md-block text-muted">' + escapeHtml(truncateString(oData.beneficiaryBankName, 18)) + '</small>'
                        : '';
                    $(nTd).html('<span class="d-block">' + escapeHtml(truncateString(primary, 18)) + '</span>' + bank);
                    // Full, untruncated value on hover — the cell truncates for layout, not for secrecy.
                    var full = (primary || '') + (bank ? ' · ' + oData.beneficiaryBankName : '');
                    if (full.trim()) $(nTd).attr('title', full);
                }
            },
            {
                data: "amount",
                className: "text-end text-nowrap fw-semibold",
                render: function (data, type, row) {
                    return formatAmount(data, row.currency);
                }
            },
            {
                data: "narration",
                fnCreatedCell: function (nTd, sData, oData) {
                    $(nTd).html(escapeHtml(truncateString(oData.narration, 20)));
                    // The narration is often the only human clue to what a payment was for — let hovering
                    // reveal the full text rather than forcing a click into the detail page.
                    if (oData.narration) $(nTd).attr('title', oData.narration);
                }
            },
            {
                data: "status",
                render: function (data, type, row) {
                    return getTranDisplayBadge(data, data, row.responseCode, false, row.extendedType);
                }
            },
            {
                data: "id",
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/transactions/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        transactionDataTableInstance = initServerSideDataTable(
            '#clientTransactionDataTable',
            '/api/client/transaction/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                createdRow: function (row, data) {
                    // The whole row opens the transaction — a big, obvious target — while the View button
                    // (or any in-row link/button) still does its own thing. Two guards keep it from getting
                    // in the way: a click that lands on an anchor/button is left alone, and a click made
                    // after selecting text is ignored so the reference/account under the cursor stays
                    // copyable (this list is full of identifiers people copy).
                    $(row).css('cursor', 'pointer').on('click', function (e) {
                        if ($(e.target).closest('a, button').length) return;
                        if (window.getSelection().toString().length) return;
                        window.location.href = '/transactions/' + data.id;
                    });
                }
            }
        );
    },
    reloadTableData: () => {
        if (transactionDataTableInstance) {
            transactionDataTableInstance.ajax.reload(null, false);
        }
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
