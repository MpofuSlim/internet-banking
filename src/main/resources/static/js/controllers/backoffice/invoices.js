let invoicesDataTable;
let currentStatusFilter = '';
let fromDate = null;
let toDate = null;
// the server's live ceiling, read off the picker input so the UI and the endpoint agree
let maxRangeDays = 31;

const setup = {
    bindUI: () => {
        maxRangeDays = parseInt($('#dateRangeFilter').data('max-range-days'), 10) || maxRangeDays;
    },
    bindEvents: () => {
        // Status filter tabs
        $('#statusTabs .nav-link').on('click', function () {
            $('#statusTabs .nav-link').removeClass('active');
            $(this).addClass('active');
            currentStatusFilter = $(this).data('status') || '';
            invoicesDataTable.ajax.reload();
        });

        // A plain navigation, not an AJAX call — the browser handles the file download, and the
        // server records the export on the audit trail as it hands the file over. The button only
        // exists for holders of INVOICE_DISCOUNTING_EXPORT (sec:authorize in invoices.html).
        $('#exportCsvBtn').on('click', function () {
            // The date window is optional on the list but REQUIRED for the export: the file is a
            // windowed extract, never "the whole table". The server refuses it anyway — this is so
            // the officer learns it here rather than from a failed download.
            if (!fromDate || !toDate) {
                displayToaster('Warning',
                    `Please select a date range first (max ${maxRangeDays} days)`, 'warning');
                return;
            }

            const params = new URLSearchParams();
            params.append('from', fromDate);
            params.append('to', toDate);
            if (currentStatusFilter) params.append('status', currentStatusFilter);
            const search = $('#datatableSearch').val();
            if (search) params.append('search', search);

            displayToaster('Preparing export', 'Your CSV download will start shortly', 'success');
            window.location.href = `/api/back-office/invoice-discounting/export?${params.toString()}`;
        });
    },
    initializeDateRangePicker: () => {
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
                'Last 7 Days': [moment().subtract(6, 'days'), moment()],
                // The widest window the server accepts — the natural "everything I may export" span.
                [`Last ${maxRangeDays} Days`]: [moment().subtract(maxRangeDays - 1, 'days'), moment()]
            }
        });

        $('#dateRangeFilter').on('apply.daterangepicker', function (ev, picker) {
            $(this).val(picker.startDate.format('YYYY-MM-DD') + ' - ' + picker.endDate.format('YYYY-MM-DD'));
            fromDate = picker.startDate.format('YYYY-MM-DD');
            toDate = picker.endDate.format('YYYY-MM-DD');
            invoicesDataTable.ajax.reload();
        });

        $('#dateRangeFilter').on('cancel.daterangepicker', function () {
            $(this).val('');
            fromDate = null;
            toDate = null;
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
                    // The tab, the search box and the date window compose — and the export sends
                    // this same triple, so the file is provably the list the screen is showing.
                    const params = {};
                    if (currentStatusFilter) params.status = currentStatusFilter;
                    if (fromDate) params.from = fromDate;
                    if (toDate) params.to = toDate;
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

        $.ajax({
            type: 'GET',
            url: '/api/back-office/invoice-discounting/needs-attention/count',
            success: function (count) {
                $('#needsAttentionBadge').text(count);
            },
            error: function () {
                $('#needsAttentionBadge').text('-');
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    setup.bindEvents();
    initializeCsrf();
    setup.loadData();
    // after loadData — the picker's apply handler reloads the table, so it must already exist
    setup.initializeDateRangePicker();
});
