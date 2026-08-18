let suppliersDataTable;

const setup = {
    loadData: () => {
        events.loadTableData();
    }
};

const events = {
    loadTableData: () => {
        const columns = [
            {
                data: "name",
                render: function (data) {
                    return escapeHtml(data);
                }
            },
            {
                data: "email",
                render: function (data) {
                    return data ? escapeHtml(data) : '<span class="text-muted">-</span>';
                }
            },
            {
                data: "discountingSupplierLimit",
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
                    if (row.discountingSupplierLimit === null || row.discountingSupplierLimit === undefined) {
                        return '<span class="text-muted">-</span>';
                    }
                    var limit = Number(row.discountingSupplierLimit);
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

        suppliersDataTable = initServerSideDataTable(
            '#suppliersDataTable',
            '/api/back-office/suppliers',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                drawCallback: function () {
                    $('#supplierCount').text(this.api().page.info().recordsTotal);
                }
            }
        );
    }
};

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
