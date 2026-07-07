let telegraphicTransferDataTable;
let currentStatusFilter = '';

const setup = {
    bindEvents: () => {
        // Status filter tabs
        $('#statusTabs .nav-link').on('click', function () {
            $('#statusTabs .nav-link').removeClass('active');
            $(this).addClass('active');
            currentStatusFilter = $(this).data('status') || '';
            telegraphicTransferDataTable.ajax.reload();
        });

        $('#downloadCsvBtn').on('click', function () {
            events.downloadCsvReport();
        });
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
                data: "reference",
                render: function (data) {
                    return data ? escapeHtml(data) : '<span class="text-muted">-</span>';
                }
            },
            {
                data: "participantName",
                render: function (data) {
                    // Client-derived text rendered to back-office staff — always escape.
                    return data ? escapeHtml(data) : '<span class="text-muted">-</span>';
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    // formatAmount renders the currency code prefix (destination currency); no stray "$".
                    return isNullOrUndefined(data) ? '<span class="text-muted">-</span>' : formatAmount(data, row.currency);
                }
            },
            {
                data: "status",
                render: function (data) {
                    return getBackOfficeReviewStatusBadge(data);
                }
            },
            {
                data: "resourceId",
                orderable: false,
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/back-office/transactions/telegraphic-transfer/" +
                        data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        telegraphicTransferDataTable = initServerSideDataTable(
            '#telegraphicTransferDataTable',
            '/api/back-office/transactions/telegraphic-transfer',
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
    downloadCsvReport: () => {
        const fromDate = $('#reportFromDate').val();
        const toDate = $('#reportToDate').val();

        if (!fromDate || !toDate) {
            displayToaster('Request failed', 'Please select both report dates', 'error');
            return;
        }

        const url = '/api/back-office/transactions/telegraphic-transfer/download?fromDate=' + fromDate + '&toDate=' + toDate;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            displayToaster('Request failed', 'Please allow popups for this website', 'error');
        }
    }
};

$(document).ready(function () {
    setup.bindEvents();
    initializeCsrf();
    setup.loadData();
});
