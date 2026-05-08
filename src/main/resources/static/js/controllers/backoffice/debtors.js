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
                        data + "/details'><i class='bi-eye'></i> View</a>";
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
