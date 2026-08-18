let invoicesDataTable;
let currentStatusFilter = '';

const setup = {
    bindEvents: () => {
        // Status filter tabs
        $('#statusTabs .nav-link').on('click', function () {
            $('#statusTabs .nav-link').removeClass('active');
            $(this).addClass('active');
            currentStatusFilter = $(this).data('status') || '';
            invoicesDataTable.ajax.reload();
        });
    },
    loadData: () => {
        events.loadTableData();
        events.loadStatusCounts();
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
                data: "supplierName",
                render: function (data) {
                    return data ? escapeHtml(data) : '<span class="text-muted">-</span>';
                }
            },
            {
                data: "debtorName",
                render: function (data) {
                    return data ? escapeHtml(data) : '<span class="text-muted">-</span>';
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    if (type === "sort" || type === "type") return data;
                    if (isNullOrUndefined(data)) return '-';
                    return (row.currency ? row.currency + ' ' : '') + formatAmount(data);
                }
            },
            {
                data: "status",
                render: function (data) {
                    return getTranDisplayBadge(data.replaceAll('_', ' '), data, '');
                }
            },
            {
                data: "id",
                orderable: false,
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/back-office/invoice-discounting/" +
                        data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        invoicesDataTable = initServerSideDataTable(
            '#invoicesDataTable',
            '/api/back-office/invoice-discounting',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                extraData: function () {
                    const params = {};
                    if (currentStatusFilter) params.status = currentStatusFilter;
                    return params;
                }
            }
        );
    },
    loadStatusCounts: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/invoice-discounting/pending-review/count',
            success: function (count) {
                $('#pendingReviewBadge').text(count);
            },
            error: function () {
                $('#pendingReviewBadge').text('-');
            }
        });

        $.ajax({
            type: 'GET',
            url: '/api/back-office/invoice-discounting/pending-approval/count',
            success: function (count) {
                $('#pendingApprovalBadge').text(count);
            },
            error: function () {
                $('#pendingApprovalBadge').text('-');
            }
        });

        $.ajax({
            type: 'GET',
            url: '/api/back-office/invoice-discounting/on-hold/count',
            success: function (count) {
                $('#onHoldBadge').text(count);
            },
            error: function () {
                $('#onHoldBadge').text('-');
            }
        });
    }
};

$(document).ready(function () {
    setup.bindEvents();
    initializeCsrf();
    setup.loadData();
});
