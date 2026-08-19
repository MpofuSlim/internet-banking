let telegraphicTransferDataTable;
// Date range drives both the list filter and the CSV export scope. Populated by the
// daterangepicker's apply/cancel events; null when no range is selected.
let fromDate = null;
let toDate = null;
// The server's live date-window ceiling (data-max-range-days on #dateRangeFilter, from admin
// System Settings) - drives the picker's span and the CSV guard so UI and server always agree.
let maxRangeDays = 92;

const setup = {
    initFilters: () => {
        maxRangeDays = parseInt($('#dateRangeFilter').data('max-range-days'), 10) || maxRangeDays;

        // Single date range for list filtering + CSV export. The cap keeps every selectable
        // range valid for the CSV endpoint, which rejects anything wider.
        $('#dateRangeFilter').daterangepicker({
            autoUpdateInput: false,
            maxSpan: {days: maxRangeDays},
            locale: {cancelLabel: 'Clear', format: 'YYYY-MM-DD'},
            ranges: {
                'Today': [moment(), moment()],
                'Yesterday': [moment().subtract(1, 'days'), moment().subtract(1, 'days')],
                'Last 7 Days': [moment().subtract(6, 'days'), moment()],
                'Last 30 Days': [moment().subtract(29, 'days'), moment()]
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
    bindEvents: () => {
        $('#filterBtn').on('click', function () {
            telegraphicTransferDataTable.ajax.reload();
        });

        $('#clearFilterBtn').on('click', function () {
            const statusSelect = document.getElementById('statusFilter');
            if (statusSelect && statusSelect.tomselect) {
                statusSelect.tomselect.setValue('ALL');
            }
            $('#searchFilter').val('');
            $('#dateRangeFilter').val('');
            fromDate = null;
            toDate = null;
            telegraphicTransferDataTable.ajax.reload();
        });

        // Enter in the search box applies the filters (matches the Filter button).
        $('#searchFilter').on('keydown', function (e) {
            if (e.key === 'Enter') {
                e.preventDefault();
                telegraphicTransferDataTable.ajax.reload();
            }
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
                    // Absolute timestamp + relative age — the age helps triage how long a
                    // request has been waiting without doing the arithmetic.
                    return moment(data).format("DD MMM YYYY HH:mm") +
                        '<span class="d-block text-muted small">' + moment(data).fromNow() + '</span>';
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
                    // formatAmount renders the currency code prefix (the currency the amount is
                    // denominated in, per the client's amount-basis choice); no stray "$".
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
                // Search is applied via the Filter button (not live), so let extraData own it.
                searching: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                },
                extraData: function () {
                    const params = {};
                    const status = $('#statusFilter').val();
                    const search = $('#searchFilter').val();
                    if (status && status !== 'ALL') params.status = status;
                    if (search && search.trim()) params.search = search.trim();
                    if (fromDate) params.fromDate = fromDate;
                    if (toDate) params.toDate = toDate;
                    return params;
                }
            }
        );
    },
    downloadCsvReport: () => {
        if (!fromDate || !toDate) {
            displayToaster('Select a date range',
                `Choose a date range (up to ${maxRangeDays} days) to download the report`, 'warning');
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
    setup.initFilters();
    setup.bindEvents();
    initializeCsrf();
    setup.loadData();
});
