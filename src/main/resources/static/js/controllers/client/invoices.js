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
                    return (row.currency ? row.currency + ' ' : '') + formatAmount(data);
                }
            },
            { data: "reference" },
            {
                data: "status",
                fnCreatedCell: function (nTd, sData, oData) {
                    $(nTd).html(getTranDisplayBadge(oData.status.replaceAll('_', ' '), oData.status, ''));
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
