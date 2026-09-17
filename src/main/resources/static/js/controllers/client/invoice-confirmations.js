/*
 * Invoices to Confirm — the debtor's (anchor's) list of invoices suppliers raised against it.
 * Modelled on invoices.js (the supplier's list); the columns are the debtor's view of the same rows.
 */
const setup = {
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
    },
    loadData: () => {
        events.loadTableData();
    }
};

// One status vocabulary for the debtor: the states BEFORE its confirmation read as the supplier's
// business, its own state leads with a warning, and everything after says where the bank has it.
// Shared with the details page so the list and the page it opens never call one state two names.
const debtorDisplayNames = {
    INITIATED: 'WITH SUPPLIER',
    PARTIALLY_APPROVED: 'WITH SUPPLIER',
    PENDING_DEBTOR_APPROVAL: 'AWAITING YOUR CONFIRMATION',
    // "PENDING BANK REVIEW", not "CONFIRMED": invoices that reached the bank before this leg existed
    // were never confirmed by anyone here, and the details page names the confirmer when there is one.
    APPROVED: 'PENDING BANK REVIEW',
    ON_HOLD: 'PENDING BANK REVIEW',
    PENDING_BANK_APPROVAL: 'PENDING BANK REVIEW',
    BANK_APPROVED: 'APPROVED BY THE BANK',
    SUBMITTED: 'APPROVED BY THE BANK',
    DISBURSED: 'DISCOUNTED',
    COMPLETED: 'COMPLETED',
    MATURED: 'DUE FOR PAYMENT',
    OVERDUE: 'OVERDUE',
    REJECTED: 'DECLINED',
    CANCELLED: 'WITHDRAWN BY SUPPLIER',
    PROCESSING_PAYOUT: 'APPROVED BY THE BANK',
    SUBMISSION_FAILED: 'WITHDRAWN BY SUPPLIER'
};

// getTranDisplayBadge colours by state family and, for some states, REPLACES the label with the
// supplier-side wording — so each debtor status is routed to a family whose arm keeps our label:
// secondary (via CANCELLED) for "not your turn yet", info (APPROVED) for "with the bank", success
// (SUBMITTED / DISBURSED) for the bank's yes, and the warning arm for the debtor's own pending state.
const debtorToneStates = {
    INITIATED: 'CANCELLED',
    PARTIALLY_APPROVED: 'CANCELLED',
    PENDING_DEBTOR_APPROVAL: 'PENDING_DEBTOR_APPROVAL',
    APPROVED: 'APPROVED',
    ON_HOLD: 'APPROVED',
    PENDING_BANK_APPROVAL: 'APPROVED',
    BANK_APPROVED: 'SUBMITTED',
    SUBMITTED: 'SUBMITTED',
    DISBURSED: 'DISBURSED',
    COMPLETED: 'DISBURSED',
    MATURED: 'MATURED',
    OVERDUE: 'OVERDUE',
    REJECTED: 'REJECTED',
    CANCELLED: 'CANCELLED',
    ERROR: 'CANCELLED',
    PROCESSING_PAYOUT: 'SUBMITTED',
    SUBMISSION_FAILED: 'CANCELLED'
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
                // supplier-entered free text — escape before DataTables injects it as HTML
                render: function (data) {
                    return escapeHtml(data);
                }
            },
            {
                data: "supplierName",
                render: function (data) {
                    return escapeHtml(truncateString(data || '-', 25));
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    if (type === "sort" || type === "type") return data;
                    return formatAmount(data, row.currency);
                }
            },
            {
                data: "dueDate",
                render: function (data, type) {
                    if (type === "sort" || type === "type") return data;
                    return data ? moment(data).format("DD MMM YYYY") : '-';
                }
            },
            {
                data: "status",
                fnCreatedCell: function (nTd, sData, oData) {
                    const token = oData.clientDisplayStatus || oData.status;
                    const toneState = debtorToneStates[token] || 'CANCELLED';
                    $(nTd).html(getTranDisplayBadge(
                        debtorDisplayNames[token] || token.replaceAll('_', ' '), toneState, ''));
                }
            },
            {
                data: "id",
                orderable: false,
                fnCreatedCell: function (nTd, sData, oData) {
                    const label = oData.status === 'PENDING_DEBTOR_APPROVAL' ? 'Review' : 'View';
                    $(nTd).html("<a class='btn btn-white btn-sm'" +
                        " href='/invoice-confirmations/" + oData.id + "'><i" +
                        " class='bi-eye'></i> " + label + "</a>");
                }
            }
        ];

        initServerSideDataTable(
            '#invoiceDataTable',
            '/api/client/invoice-discounting/confirmations/all',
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
