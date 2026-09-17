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
        // Status, date window and search apply together on Filter — the STP messages screen's
        // model, so the two back-office queues behave the same way under the same hands.
        $('#filterBtn').on('click', function () {
            events.applyFilters();
        });

        $('#clearFilterBtn').on('click', function () {
            const statusSelect = document.getElementById('statusFilter');
            if (statusSelect && statusSelect.tomselect) {
                statusSelect.tomselect.setValue('ALL');
            }
            $('#dateRangeFilter').val('');
            fromDate = null;
            toDate = null;
            currentStatusFilter = '';
            invoicesDataTable.ajax.reload();
        });

        // The chip is the alarm AND the way to act on it: one click filters to exactly the invoices
        // it is counting, so the number and the list can never tell different stories.
        $('#needsAttentionChip').on('click', function (event) {
            event.preventDefault();
            const statusSelect = document.getElementById('statusFilter');
            if (statusSelect && statusSelect.tomselect) {
                statusSelect.tomselect.setValue('ERROR');
            }
            events.applyFilters();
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
        });

        $('#dateRangeFilter').on('cancel.daterangepicker', function () {
            $(this).val('');
            fromDate = null;
            toDate = null;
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
                    // pass the currency IN — without it formatAmount falls back to a "$"
                    // prefix and the cell reads "USD $999.00"
                    return formatAmount(data, row.currency);
                }
            },
            {
                data: "status",
                render: function (data) {
                    // Same business names the status filter above speaks — an officer who
                    // filters by "Pending Review" must see rows badged "PENDING REVIEW",
                    // not the raw APPROVED the client-side lifecycle calls it.
                    const displayNames = {
                        PENDING_DEBTOR_APPROVAL: 'AWAITING DEBTOR',
                        APPROVED: 'PENDING REVIEW',
                        PENDING_BANK_APPROVAL: 'PARTIALLY APPROVED',
                        // one name from the bank's approval until the money lands — the in-flight
                        // payout (SUBMITTED) is a job detail, not a state an officer acts on
                        BANK_APPROVED: 'APPROVED - PENDING DISBURSEMENT',
                        SUBMITTED: 'APPROVED - PENDING DISBURSEMENT',
                        ERROR: 'NEEDS ATTENTION'
                    };
                    return getTranDisplayBadge(displayNames[data] || data.replaceAll('_', ' '), data, '');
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

        // The header badge counts what the current filter matches. Driven off the table's own
        // draw rather than a separate count call, so the number beside the title can never
        // disagree with the rows underneath it.
        invoicesDataTable.on('draw.dt', function () {
            $('#invoiceCount').text(invoicesDataTable.page.info().recordsDisplay);
        });
    },
    applyFilters: () => {
        const status = $('#statusFilter').val();
        currentStatusFilter = (!status || status === 'ALL') ? '' : status;
        invoicesDataTable.ajax.reload();
    },
    loadStatusCounts: () => {
        // Only the needs-attention count has a surface now that the status tabs are one select —
        // the pending-review / pending-approval / on-hold count endpoints stay for the API, but
        // nothing on this screen shows them, so nothing fetches them.
        $.ajax({
            type: 'GET',
            url: '/api/back-office/invoice-discounting/needs-attention/count',
            success: function (count) {
                $('#needsAttentionBadge').text(count);
                // Shown only when it has something to say. A chip permanently reading "0 needing
                // attention" is a line of the page header spent telling the officer nothing.
                toggleElementVisibility('needsAttentionChip', count > 0);
            },
            error: function () {
                // The count is unknown, not zero — say so rather than implying all-clear.
                $('#needsAttentionBadge').text('-');
                toggleElementVisibility('needsAttentionChip', true);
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
