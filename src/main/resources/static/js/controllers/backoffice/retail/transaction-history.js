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
                    return escapeHtml(truncateString(data, 15));
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    return formatAmount(data, row.currency);
                }
            },
            {
                data: "narration",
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
                    // One detail page for every kind of row; the server picks its buttons from the row's kind.
                    return "<a class='btn btn-white btn-sm' href='/back-office/transactions/" + encodeURIComponent(data) + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        transactionDataTableInstance = initServerSideDataTable(
            '#clientTransactionDataTable',
            '/api/back-office/transactions/paginated',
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
