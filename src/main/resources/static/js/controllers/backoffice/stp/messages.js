/**
 * Back Office STP Messages Controller — read-only list of the MT103 traffic exchanged with TrustLink.
 * Each row links to the standalone details page (backoffice/stp/message-details.js).
 */
let stpMessagesDataTable;
let directionFilter, statusFilter, referenceFilter, accountFilter;
// Fed by the daterangepicker (paved path: backoffice/transactions/rtgs.js) - null means no date filter.
let fromDate = null, toDate = null;

const setup = {
    bindUI: () => {
        directionFilter = $('#directionFilter');
        statusFilter = $('#statusFilter');
        referenceFilter = $('#referenceFilter');
        accountFilter = $('#accountFilter');

        // Deep link: /back-office/stp/messages?reference=REF123 opens pre-filtered - the URL other
        // screens and tickets can point at. The table first loads after this, so no extra reload.
        const linkedReference = new URLSearchParams(window.location.search).get('reference');
        if (!isNullOrUndefined(linkedReference) && linkedReference.trim() !== '') {
            referenceFilter.val(linkedReference.trim());
        }
    },
    initializeDateRangePicker: () => {
        // Identical picker to the RTGS Review queue - the two RTGS screens must feel like one tool.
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
        setup.initializeDataTable();
        events.loadGateStatus();
    },
    initializeDataTable: () => {
        initServerSideDataTable(
            '#stpMessagesDataTable',
            '/api/back-office/stp/messages/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                // The upstream owns sorting (created DESC) and offers no free-text search — the filter
                // row is the search, so DataTables' own box would only promise something it cannot do.
                searching: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'},
                extraData: () => helpers.activeFilters()
            }
        );
        // The init helper does not return the API; grab it by selector for row()/ajax.reload().
        stpMessagesDataTable = $('#stpMessagesDataTable').DataTable();
    },
    onClickEvents: () => {
        $('#filterBtn').on('click', function () {
            // Back to page one: a filter applied on page 9 of the old result set shows an empty table.
            stpMessagesDataTable.ajax.reload();
        });

        $('#clearFilterBtn').on('click', function () {
            // tom-select owns the rendered control - resetting the underlying <select> alone
            // would leave the visible value stale (same idiom as the RTGS review clear).
            ['directionFilter', 'statusFilter'].forEach(function (id) {
                const select = document.getElementById(id);
                if (select && select.tomselect) {
                    select.tomselect.setValue('ALL');
                }
            });

            referenceFilter.val('');
            accountFilter.val('');
            $('#dateRangeFilter').val('');
            fromDate = null;
            toDate = null;

            stpMessagesDataTable.ajax.reload();
        });
    }
}

const events = {
    loadGateStatus: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/stp/messages/business-day-status',
            success: function (status) {
                // Only a closed gate earns a banner - on a business day the list speaks for itself.
                if (isNullOrUndefined(status) || status.businessDay !== false) {
                    return;
                }
                const reason = isNullOrUndefined(status.holidayName) ? '' : ` — ${status.holidayName}`;
                const releaseDay = isNullOrUndefined(status.nextBusinessDay)
                    ? 'the next business day'
                    : moment(status.nextBusinessDay).format("DD MMM YYYY");
                $('#gateClosedStripText')
                    .text(`Non-business day${reason}. Outbound RTGS is held; queued messages release on ${releaseDay}.`);
                toggleElementVisibility('gateClosedStrip', true);
            },
            error: function () {
                // Information, not a control - a failed read stays silent rather than toasting on page open.
            }
        });
    }
}

const helpers = {
    activeFilters: () => {
        // 'ALL' is the tom-select sentinel for "no filter" - the API expects the param absent/blank.
        const unlessAll = (value) => value === 'ALL' ? '' : value;
        return {
            from: fromDate,
            to: toDate,
            direction: unlessAll(directionFilter.val()),
            status: unlessAll(statusFilter.val()),
            reference: referenceFilter.val().trim(),
            account: accountFilter.val().trim()
        };
    },
    humanize: (value) => isNullOrUndefined(value) ? '' : value.replaceAll('_', ' '),
    directionBadge: (direction) => {
        if (isNullOrUndefined(direction)) {
            return '<span class="text-muted">-</span>';
        }
        // Inbound money in, outbound money out — two colours so a mixed list reads at a glance.
        const tone = direction === 'INBOUND' ? 'info' : 'primary';
        return `<span class="badge bg-soft-${tone} text-${tone}">
                <span class="legend-indicator bg-${tone}"></span>${escapeHtml(helpers.humanize(direction))}</span>`;
    },
    statusBadge: (status) => {
        if (isNullOrUndefined(status)) {
            return '<span class="text-muted">-</span>';
        }

        // SUBMITTED is the normal outbound terminal in this release - the MT file has been handed to
        // TrustLink and nothing more is expected back - so it reads as delivery, not as limbo grey.
        let tone = 'secondary';
        if (status === 'SETTLED' || status === 'COMPLETED') {
            tone = 'success';
        } else if (status === 'SUBMITTED') {
            tone = 'info';
        } else if (status === 'FAILED' || status === 'ERROR' || status === 'REJECTED') {
            tone = 'danger';
        } else if (status === 'PENDING' || status === 'PROCESSING') {
            tone = 'warning';
        }

        return `<span class="badge bg-soft-${tone} text-${tone}">
                <span class="legend-indicator bg-${tone}"></span>${escapeHtml(helpers.humanize(status))}</span>`;
    },
    tableColumns: () => [
        {
            data: 'created',
            render: function (data) {
                return isNullOrUndefined(data) ? '-' : moment(data).format("DD MMM YYYY HH:mm");
            }
        },
        {
            data: 'direction',
            render: function (data) {
                return helpers.directionBadge(data);
            }
        },
        {
            data: 'paymentReference',
            render: function (data) {
                return isNullOrUndefined(data)
                    ? '<span class="text-muted">-</span>'
                    : `<code>${escapeHtml(data)}</code>`;
            }
        },
        {
            data: 'amount',
            className: 'text-end',
            render: function (data, type, row) {
                return isNullOrUndefined(data) ? '-' : formatAmount(row.amount, row.currency);
            }
        },
        {
            data: 'beneficiaryName',
            render: function (data) {
                return isNullOrUndefined(data)
                    ? '<span class="text-muted">-</span>'
                    : escapeHtml(data);
            }
        },
        {
            data: 'status',
            render: function (data) {
                return helpers.statusBadge(data);
            }
        },
        {
            data: 'id',
            render: function (data) {
                // A real link, not a button: ops open messages in new tabs beside TrustLink/SWIFT
                // screens, and the URL is what gets pasted into tickets.
                return `<a class="btn btn-sm btn-soft-primary" href="/back-office/stp/messages/${escapeHtml(data)}">
                        <i class="bi-eye"></i> Details</a>`;
            }
        }
    ]
}

$(document).ready(function () {
    initializeCsrf();
    setup.bindUI();
    setup.initializeDateRangePicker();
    setup.onClickEvents();
    setup.loadData();
});
