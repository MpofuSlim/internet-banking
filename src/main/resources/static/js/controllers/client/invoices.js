const setup = {
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
    },
    loadData: () => {
        events.loadTableData();
    }
};

const events = {
    loadTableData: () => {
        const columns = [
            {
                data: "created",
                render: function (data, type) {
                    if (type === "sort" || type === "type") return data;
                    return moment(data).format("DD MMM YYYY HH:mm");
                }
            },
            {
                data: "invoiceNumber",
                // client-entered free text — escape before DataTables injects it as HTML
                render: function (data) {
                    return escapeHtml(data);
                }
            },
            {
                data: "debtorName",
                render: function (data) {
                    return escapeHtml(truncateString(data || '-', 25));
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    if (type === "sort" || type === "type") return data;
                    // pass the currency IN — without it formatAmount falls back to a "$"
                    // prefix and the cell reads "USD $999.00"
                    return formatAmount(data, row.currency);
                }
            },
            { data: "reference" },
            {
                data: "status",
                fnCreatedCell: function (nTd, sData, oData) {
                    // clientDisplayStatus is the backend's one authoritative client-facing status
                    // (InvoiceMapper): ERROR arrives pre-split as PROCESSING_PAYOUT (bank-approved,
                    // payout being re-driven — in-flight tone) or SUBMISSION_FAILED (never queued —
                    // resubmit is the fix). Labels match the invoice details banner, so the list and
                    // the page it opens never call one state two different things.
                    const token = oData.clientDisplayStatus || oData.status;
                    // From the bank's approval until the money lands the supplier sees ONE state —
                    // the in-flight payout (SUBMITTED) and a payout being re-driven (PROCESSING_PAYOUT)
                    // are the bank's business, not a change the supplier should read anything into.
                    const displayNames = {
                        INITIATED: 'AUTH APPROVAL PENDING',
                        PENDING_DEBTOR_APPROVAL: 'AWAITING DEBTOR CONFIRMATION',
                        APPROVED: 'APPROVED - PENDING BANK REVIEW',
                        BANK_APPROVED: 'BANK APPROVED - PENDING DISBURSEMENT',
                        SUBMITTED: 'BANK APPROVED - PENDING DISBURSEMENT',
                        PROCESSING_PAYOUT: 'BANK APPROVED - PENDING DISBURSEMENT'
                    };
                    // borrow the badge helper's colour families for the two derived tokens
                    const toneState = token === 'PROCESSING_PAYOUT' ? 'BANK_APPROVED'
                        : token === 'SUBMISSION_FAILED' ? 'ERROR' : oData.status;
                    $(nTd).html(getTranDisplayBadge(
                        displayNames[token] || token.replaceAll('_', ' '), toneState, ''));
                }
            },
            {
                data: "id",
                orderable: false,
                fnCreatedCell: function (nTd, sData, oData) {
                    $(nTd).html("<a class='btn btn-white btn-sm'" +
                        " href='/invoice-discounting/" + oData.id + "'><i" +
                        " class='bi-eye'></i> View</a>");
                }
            }
        ];

        initServerSideDataTable(
            '#invoiceDataTable',
            '/api/client/invoice-discounting/all',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                }
            }
        );
    }
};

$(document).ready(function () {
    setup.initializeComponents();
    initializeCsrf();
    setup.loadData();
});
