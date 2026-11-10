// The bank's own ZIMRA tax payments. Modelled on backoffice/retail/transaction-history.js: same table,
// same helpers, pointed at the bank tax list.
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
                render: function (data) {
                    return moment(data).format("DD MMM YYYY HH:mm");
                }
            },
            {
                data: "sourceAccount"
            },
            {
                data: "beneficiaryName",
                render: function (data) {
                    return escapeHtml(truncateString(data, 25));
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    return formatAmount(data, row.currency);
                }
            },
            {
                data: "initiatorName",
                render: function (data) {
                    return escapeHtml(truncateString(data, 20));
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
                    return "<a class='btn btn-white btn-sm' href='/back-office/bank-tax/payments/" + encodeURIComponent(data) + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        transactionDataTableInstance = initServerSideDataTable(
            '#bankTaxPaymentDataTable',
            '/api/back-office/bank-tax/payments/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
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
