/**
 * Back Office Client Approvals queue — the list of client changes one officer captured and another
 * must decide. The decision itself lives on the details page (approval-details.js); this screen only
 * finds the work. Shared naming (operation labels, status tones) comes from change-request-common.js
 * so the row and the page it opens cannot describe the same request differently.
 */
let changeRequestsDataTable;
let statusFilter;
// Set only when the officer arrived from a client's page. Null means "every client".
let clientFilter = null;
// The date window, as the picker leaves it. Null means "no bound" — the window is OPTIONAL here.
let fromDate = null;
let toDate = null;

const setup = {
    bindUI: () => {
        statusFilter = $('#statusFilter');
        setup.applyStatusFromUrl();
        setup.applyClientFromUrl();
    },

    /**
     * Honour a ?status= on the address, so the dashboard card and the notification links can open
     * this page already showing what they were counting. Applied BEFORE the table loads — the
     * select's value is what the first request sends, so setting it afterwards would flash the
     * default queue and then reload.
     *
     * Only a value this screen actually offers: an unknown one would send the server a filter nobody
     * can see or clear, and leave the select reading something the list is not.
     *
     * Then the parameter is STRIPPED from the address bar. It is an opening instruction, not a
     * description of the page: the dropdown is what says which filter is showing, and the moment the
     * officer changes it — or presses Clear — a parameter left behind would contradict the screen,
     * so a refresh, a bookmark or a link pasted into a ticket would all reopen a filter they had
     * explicitly cleared. Stripping it also spares the empty-valued "All requests" option needing a
     * spelling of its own. replaceState, so no history entry is spent on it.
     */
    applyStatusFromUrl: () => {
        const url = new URL(window.location.href);
        const requested = url.searchParams.get('status');
        if (!requested) {
            return;
        }
        url.searchParams.delete('status');
        window.history.replaceState({}, '', url);

        const offered = statusFilter.find('option').map(function () {
            return this.value;
        }).get();
        if (offered.indexOf(requested) === -1) {
            return;
        }
        setup.selectStatus(requested);
    },

    /**
     * A ?clientId= narrows the queue to the client the officer came from, so the badge that said
     * "3 changes awaiting approval" opens exactly those three rather than every client's pending work.
     *
     * Stripped from the address like the status, and — unlike the status, which the dropdown states —
     * REPLACED by a visible chip. A silently narrowed queue is worse than an unfiltered one: it omits
     * other clients' work with nothing on screen to say so, and "nothing waiting" would read as fact.
     */
    applyClientFromUrl: () => {
        const url = new URL(window.location.href);
        const requested = url.searchParams.get('clientId');
        if (!requested) {
            return;
        }
        url.searchParams.delete('clientId');
        window.history.replaceState({}, '', url);

        clientFilter = requested;
        // Named once the rows arrive — the id alone means nothing to a person. Until then the chip
        // still says the queue is narrowed, which is the part that must never be missing.
        $('#clientFilterText').text('One client only');
        toggleElementVisibility('clientFilterChip', true);
    },

    /**
     * tom-select owns the rendered control — setting the underlying <select> alone leaves the
     * dropdown reading the old choice while the table shows the new one. Same idiom as the clear
     * button and the STP messages screen.
     */
    /**
     * The capture-date window. Modelled on the invoices picker, minus its maxSpan: that ceiling
     * exists because an invoice EXPORT takes data out of the bank, and this is a screen read.
     *
     * autoUpdateInput false, so the box stays empty until a range is actually applied — otherwise it
     * opens pre-filled with today and the queue silently hides everything captured before this
     * morning, which reads as an empty queue rather than as a filter.
     */
    initializeDateRangePicker: () => {
        $('#dateRangeFilter').daterangepicker({
            autoUpdateInput: false,
            locale: {
                cancelLabel: 'Clear',
                format: 'YYYY-MM-DD'
            },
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

    selectStatus: (status) => {
        const select = document.getElementById('statusFilter');
        if (select && select.tomselect) {
            select.tomselect.setValue(status, true);
        } else {
            statusFilter.val(status);
        }
    },
    loadData: () => {
        initServerSideDataTable(
            '#changeRequestsDataTable',
            '/api/back-office/onboarding/requests/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                // The server owns the ordering (oldest work first while filtering to the open queue,
                // newest first for history) and there is no free-text search behind this list, so
                // DataTables' own box would promise something the endpoint cannot do.
                searching: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'},
                // Every control on the bar rides the same request, so the list is always the answer
                // to the whole bar rather than to whichever filter was applied last.
                extraData: () => ({
                    status: statusFilter.val(),
                    clientId: clientFilter,
                    search: $('#datatableSearch').val(),
                    from: fromDate,
                    to: toDate
                })
            }
        );
        // The init helper does not return the API; grab it by selector for ajax.reload().
        changeRequestsDataTable = $('#changeRequestsDataTable').DataTable();

        // Name the client on the chip as soon as any row can tell us what it is called. The id came
        // in on the URL and means nothing to a person; the rows carry the name the officer knows.
        changeRequestsDataTable.on('draw.dt', function () {
            if (!clientFilter) {
                return;
            }
            const row = changeRequestsDataTable.rows({page: 'current'}).data().toArray()
                .find(item => changeRequest.hasText(item.clientName));
            $('#clientFilterText').text(row ? row.clientName : 'One client only');
        });

        events.loadCounts();
    },
    onClickEvents: () => {
        $('#filterBtn').on('click', function () {
            // Back to page one: a filter applied on page 9 of the old result set shows an empty table.
            events.applyFilter();
        });

        // Clear means CLEAR: every control on the bar, plus the client narrowing an officer may have
        // arrived with. A Clear that leaves one filter standing is worse than none — the officer
        // believes they are looking at the whole queue and they are not.
        $('#clearFilterBtn').on('click', function () {
            // tom-select owns the rendered control — resetting the underlying <select> alone reloads
            // the right rows while the dropdown still reads the old choice, so the screen tells the
            // checker it is showing something it is not. Same idiom as the STP messages clear.
            setup.selectStatus(OPEN_STATUS);
            $('#datatableSearch').val('');
            $('#dateRangeFilter').val('');
            fromDate = null;
            toDate = null;
            clientFilter = null;
            toggleElementVisibility('clientFilterChip');
            events.applyFilter();
        });

        // Enter in the search box searches, rather than doing nothing and looking broken. There is no
        // <form> here on purpose (see the template), so the key has to be handled explicitly.
        $('#datatableSearch').on('keydown', function (event) {
            if (event.key === 'Enter') {
                event.preventDefault();
                events.applyFilter();
            }
        });

        // Removing the client narrowing puts the whole queue back. The status dropdown is left
        // exactly as it is: the officer chose that, this only widens who it covers.
        $('#clearClientFilterBtn').on('click', function () {
            clientFilter = null;
            toggleElementVisibility('clientFilterChip');
            events.applyFilter();
        });

        // The chip is the alarm AND the way to act on it: one click filters the queue to exactly the
        // requests it is counting, so the number and the list can never tell different stories.
        $('#notAppliedChip').on('click', function (event) {
            event.preventDefault();
            setup.selectStatus(FAILED_STATUS);
            events.applyFilter();
        });
    }
};

const events = {
    /** Back to page one — a filter applied on page 9 of the old result set shows an empty table. */
    applyFilter: () => changeRequestsDataTable.ajax.reload(),

    /** Both header numbers arrive in one response — they decorate one header, so they cost one call. */
    loadCounts: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/onboarding/requests/pending/count',
            success: function (response) {
                if (isNullOrUndefined(response)) {
                    toggleElementsVisibility(['pendingChip', 'notAppliedChip']);
                    return;
                }
                // A chip that permanently reads zero is a chip people stop seeing.
                $('#pendingChipCount').text(response.pending);
                toggleElementVisibility('pendingChip', response.pending > 0);

                $('#notAppliedBadge').text(response.failed);
                toggleElementVisibility('notAppliedChip', response.failed > 0);
            },
            error: function () {
                // The counts decorate the page; they are never the reason a checker cannot work, so a
                // failed read hides the chips rather than shouting at them. The queue itself still
                // lists every state, so nothing here is the only route to the work.
                toggleElementsVisibility(['pendingChip', 'notAppliedChip']);
            }
        });
    }
};

const helpers = {
    tableColumns: () => [
        {
            data: 'created',
            render: function (data) {
                // One line: the column is a fixed-width value, and wrapping it doubles every row.
                return isNullOrUndefined(data)
                    ? `<span class="text-muted">${EMPTY_VALUE}</span>`
                    : `<span class="text-nowrap">${moment(data).format("DD MMM YYYY HH:mm")}</span>`;
            }
        },
        {
            data: 'operation',
            render: function (data) {
                return escapeHtml(changeRequest.operationLabel(data));
            }
        },
        {
            data: 'clientName',
            render: function (data) {
                return changeRequest.hasText(data)
                    ? escapeHtml(data)
                    : `<span class="text-muted">${EMPTY_VALUE}</span>`;
            }
        },
        {
            data: 'displayName',
            render: function (data) {
                return changeRequest.hasText(data)
                    ? escapeHtml(data)
                    : `<span class="text-muted">${EMPTY_VALUE}</span>`;
            }
        },
        {
            data: 'makerName',
            render: function (data) {
                return changeRequest.hasText(data)
                    ? escapeHtml(data)
                    : `<span class="text-muted">${EMPTY_VALUE}</span>`;
            }
        },
        {
            data: 'status',
            render: function (data) {
                return changeRequest.statusBadge(data);
            }
        },
        {
            data: 'id',
            orderable: false,
            render: function (data) {
                // A link, not a button: the request has its own address, so it opens in a new tab,
                // can be pasted into a ticket, and is the same URL the approvers' email points at.
                // Every row opens, decided ones included — a maker comes here to find out WHY theirs
                // was rejected, and the reason lives on that page.
                return `<a class="btn btn-sm btn-soft-primary"
                           href="/back-office/onboarding/approvals/${encodeURIComponent(data)}">
                            <i class="bi-eye me-1"></i> Review
                        </a>`;
            }
        }
    ]
};

$(document).ready(function () {
    setup.bindUI();
    // Before loadData: the picker's apply handler reloads the table, so it has to exist by the time
    // anything can be applied.
    setup.initializeDateRangePicker();
    setup.loadData();
    setup.onClickEvents();
});
