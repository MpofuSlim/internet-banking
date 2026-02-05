/**
 * Back Office RTGS Transactions Controller
 */
let rtgsTable = null;
let fromDate = null;
let toDate = null;

$(document).ready(function() {
    initializeCsrf();

    // Note: TomSelect is initialized in the HTML template IIFE

    // Initialize DateRangePicker
    $('#dateRangeFilter').daterangepicker({
        autoUpdateInput: false,
        maxSpan: { days: 7 },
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

    // Initialize DataTable with direct configuration
    rtgsTable = $('#rtgsTransactionDataTable').DataTable({
        processing: true,
        serverSide: true,
        ajax: {
            url: '/api/back-office/transactions/rtgs',
            type: 'GET',
            data: function(d) {
                // Build request parameters
                const params = {
                    draw: d.draw,
                    start: d.start,
                    length: d.length
                };

                // Add filter parameters
                const status = $('#statusFilter').val();
                const reference = $('#referenceFilter').val();

                if (status && status !== 'ALL') {
                    params.status = status;
                }
                if (reference && reference.trim()) {
                    params.reference = reference.trim();
                }
                if (fromDate) {
                    params.fromDate = fromDate;
                }
                if (toDate) {
                    params.toDate = toDate;
                }

                return params;
            }
        },
        columns: [
            {
                data: "created",
                render: function(data) {
                    return data ? moment(data).format("DD MMM YYYY HH:mm") : '-';
                }
            },
            { data: "reference", defaultContent: "-" },
            {
                data: "sourceAccountName",
                render: function(data, type, row) {
                    const sender = row.sourceAccountName || row.sourceAccount || '-';
                    return truncateString(sender, 20);
                }
            },
            {
                data: "amount",
                render: function(data, type, row) {
                    return formatAmount(row.amount, row.currency);
                }
            },
            {
                data: "beneficiaryName",
                render: function(data) {
                    return truncateString(data || '-', 20);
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
        ],
        pageLength: 10,
        ordering: false,
        searching: false,
        language: {
            zeroRecords: '<div class="text-center p-4"><p class="mb-0">No data to show</p></div>',
            processing: '<div class="spinner-border text-primary" role="status"><span class="visually-hidden">Loading...</span></div>'
        },
        drawCallback: function(settings) {
            // Update total count display
            var info = this.api().page.info();
            $('#datatableWithPaginationInfoTotalQty').text(info.recordsTotal);
        }
    });

    // Filter button click
    $('#filterBtn').on('click', function() {
        rtgsTable.ajax.reload();
    });

    // Clear filter button click
    $('#clearFilterBtn').on('click', function() {
        // Reset status
        const statusSelect = document.getElementById('statusFilter');
        if (statusSelect && statusSelect.tomselect) {
            statusSelect.tomselect.setValue('ALL');
        }

        // Reset reference
        $('#referenceFilter').val('');

        // Reset date
        $('#dateRangeFilter').val('');
        fromDate = null;
        toDate = null;

        // Reload
        rtgsTable.ajax.reload();
    });

    // Page length change
    $('#datatableEntries').on('change', function() {
        rtgsTable.page.len($(this).val()).draw();
    });

    // Download CSV button
    $('#downloadCsvBtn').on('click', function() {
        if (!fromDate || !toDate) {
            displayToaster('Warning', 'Please select a date range first (max 7 days)', 'warning');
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
    return badges[status] || '<span class="badge bg-soft-dark text-dark">' + status + '</span>';
}
