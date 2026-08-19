/**
 * Back Office RTGS Review Controller
 */
let fromDate = null;
let toDate = null;
// The server's live date-window ceiling (data-max-range-days on #dateRangeFilter, from admin
// System Settings) - drives the picker's span and the download guard so UI and server always agree.
let maxRangeDays = 31;

function getRtgsTable() {
    return HSCore.components.HSDatatables.getItem(0);
}

$(document).ready(function() {
    initializeCsrf();

    maxRangeDays = parseInt($('#dateRangeFilter').data('max-range-days'), 10) || maxRangeDays;

    // Initialize DateRangePicker
    $('#dateRangeFilter').daterangepicker({
        autoUpdateInput: false,
        maxSpan: { days: maxRangeDays },
        locale: {
            cancelLabel: 'Clear',
            format: 'YYYY-MM-DD'
        },
        ranges: {
            'Today': [moment(), moment()],
            'Yesterday': [moment().subtract(1, 'days'), moment().subtract(1, 'days')],
            'Last 7 Days': [moment().subtract(6, 'days'), moment()]
        }
    });

    $('#dateRangeFilter').on('apply.daterangepicker', function(ev, picker) {
        $(this).val(picker.startDate.format('YYYY-MM-DD') + ' - ' + picker.endDate.format('YYYY-MM-DD'));
        fromDate = picker.startDate.format('YYYY-MM-DD');
        toDate = picker.endDate.format('YYYY-MM-DD');
    });

    $('#dateRangeFilter').on('cancel.daterangepicker', function() {
        $(this).val('');
        fromDate = null;
        toDate = null;
    });

    const columns = [
        {
            data: "processed",
            render: function(data) {
                return data ? moment(data).format("DD MMM YYYY HH:mm") : '-';
            }
        },
        { data: "reference", defaultContent: "-" },
        {
            data: "sourceAccountName",
            render: function(data, type, row) {
                return truncateString(row.sourceAccountName || row.sourceAccount || '-', 20);
            }
        },
        {
            data: "amount",
            render: function(data, type, row) {
                return formatAmount(row.amount, row.currency);
            }
        },
        { data: "beneficiaryBankName", defaultContent: "-" },
        {
            data: "notificationStatus",
            render: function(data) {
                return getStpStatusBadge(data);
            }
        },
        {
            data: "id",
            render: function(data) {
                return '<a class="btn btn-white btn-sm" href="/back-office/transactions/rtgs/' + data + '"><i class="bi-eye"></i> View</a>';
            }
        }
    ];

    initServerSideDataTable(
        '#rtgsTransactionDataTable',
        '/api/back-office/transactions/rtgs',
        columns,
        {
            ordering: false,
            searching: false,
            pagination: "datatablePagination",
            info: {
                totalQty: "#datatableWithPaginationInfoTotalQty"
            },
            extraData: function() {
                const params = {};
                const status = $('#statusFilter').val();
                const reference = $('#referenceFilter').val();

                if (status && status !== 'ALL') params.status = status;
                if (reference && reference.trim()) params.reference = reference.trim();
                if (fromDate) params.fromDate = fromDate;
                if (toDate) params.toDate = toDate;

                return params;
            }
        }
    );

    // Filter button click
    $('#filterBtn').on('click', function() {
        getRtgsTable().ajax.reload();
    });

    // Clear filter button click
    $('#clearFilterBtn').on('click', function() {
        const statusSelect = document.getElementById('statusFilter');
        if (statusSelect && statusSelect.tomselect) {
            statusSelect.tomselect.setValue('ALL');
        }

        $('#referenceFilter').val('');
        $('#dateRangeFilter').val('');
        fromDate = null;
        toDate = null;

        getRtgsTable().ajax.reload();
    });

    // Download CSV button
    $('#downloadCsvBtn').on('click', function() {
        if (!fromDate || !toDate) {
            displayToaster('Warning', `Please select a date range first (max ${maxRangeDays} days)`, 'warning');
            return;
        }
        window.location.href = '/api/back-office/transactions/rtgs/download?fromDate=' + fromDate + '&toDate=' + toDate;
    });
});

function getStpStatusBadge(status) {
    const badges = {
        'PENDING': '<span class="badge bg-soft-primary text-primary"><span class="legend-indicator bg-primary"></span>PENDING SUBMISSION</span>',
        'PENDING_REVIEW': '<span class="badge bg-soft-info text-info"><span class="legend-indicator bg-info"></span>PENDING REVIEW</span>',
        'SUBMITTED': '<span class="badge bg-soft-success text-success"><span class="legend-indicator bg-success"></span>SUBMITTED</span>',
        'REVIEW_REJECTED': '<span class="badge bg-soft-danger text-danger"><span class="legend-indicator bg-danger"></span>REJECTED</span>',
        'NOT_REQUIRED': '<span class="badge bg-soft-secondary text-secondary"><span class="legend-indicator bg-secondary"></span>NOT APPLICABLE</span>'
    };
    return badges[status] || '<span class="badge bg-soft-dark text-dark">' + escapeHtml(status.replaceAll('_', ' ')) + '</span>';
}
