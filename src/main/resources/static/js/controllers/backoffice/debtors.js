let debtorsDataTable;

const setup = {
    loadData: () => {
        events.loadTableData();
    }
};

const events = {
    loadTableData: () => {
        const columns = [
            { data: "name" },
            {
                data: "email",
                render: function (data) {
                    return data || '<span class="text-muted">-</span>';
                }
            },
            {
                data: "discountingDebtorLimit",
                render: function (data) {
                    return (data === null || data === undefined)
                        ? '<span class="text-muted">No limit</span>'
                        : Number(data).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
                }
            },
            {
                data: "outstandingAmount",
                render: function (data) {
                    return (data === null || data === undefined)
                        ? '<span class="text-muted">-</span>'
                        : Number(data).toLocaleString(undefined, { minimumFractionDigits: 2, maximumFractionDigits: 2 });
                }
            },
            {
                data: null,
                orderable: false,
                render: function (_data, _type, row) {
                    if (row.discountingDebtorLimit === null || row.discountingDebtorLimit === undefined) {
                        return '<span class="text-muted">-</span>';
                    }
                    var limit = Number(row.discountingDebtorLimit);
                    var outstanding = Number(row.outstandingAmount || 0);
                    if (limit <= 0) return '<span class="text-muted">-</span>';
                    var pct = (outstanding / limit) * 100;
                    var cls = pct > 100 ? 'text-danger' : (pct >= 80 ? 'text-warning' : 'text-success');
                    return '<span class="' + cls + '">' + pct.toFixed(1) + '%</span>';
                }
            },
            {
                data: "created",
                render: function (data, type) {
                    if (type === "sort" || type === "type") return data;
                    return moment(data).format("DD MMM YYYY HH:mm");
                }
            },
            {
                data: "id",
                orderable: false,
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/back-office/clients/corporates/" +
                        data + "/invoice-discounting'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        debtorsDataTable = initServerSideDataTable(
            '#debtorsDataTable',
            '/api/back-office/debtors',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                drawCallback: function () {
                    $('#debtorCount').text(this.api().page.info().recordsTotal);
                }
            }
        );
    }
};

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
