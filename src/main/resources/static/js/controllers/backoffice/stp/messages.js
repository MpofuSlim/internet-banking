/**
 * Back Office STP Messages Controller — read-only list of the MT103 traffic exchanged with TrustLink.
 * Each row links to the standalone details page (backoffice/stp/message-details.js).
 */
let stpMessagesDataTable;
let directionFilter, statusFilter, referenceFilter, accountFilter;
// Fed by the daterangepicker (paved path: backoffice/transactions/rtgs.js) - null means no date filter.
let fromDate = null, toDate = null;
// The server's live date-window ceiling (data-max-range-days on #dateRangeFilter, from admin
// System Settings) - drives the picker's span and the export guard so UI and server always agree.
let maxRangeDays = 31;
// True only while TrustLink's calendar says today is a non-business day (set by loadGateStatus).
// An outbound PENDING message is then HELD until the next business day, not merely queued for the
// next poller run - a distinction the status badge says out loud.
let gateClosed = false;
// When the tile counts were last fetched - the tab-refocus refresh throttles on this so an
// alt-tabbing operator does not fan five upstream count queries out on every focus.
let tilesLoadedAt = 0;
// Set by bindUI when the page is opened with ?preset=pending - loadData opens the approval
// queue panel once the handlers exist.
let openApprovalQueueOnLoad = false;

const setup = {
    bindUI: () => {
        directionFilter = $('#directionFilter');
        statusFilter = $('#statusFilter');
        referenceFilter = $('#referenceFilter');
        accountFilter = $('#accountFilter');

        // Parsed HERE, not in initializeDateRangePicker: the ?preset= handling below can apply the
        // failed-inbound window before the picker initialises, and it must use the server's cap.
        maxRangeDays = parseInt($('#dateRangeFilter').data('max-range-days'), 10) || maxRangeDays;

        // Deep link: /back-office/stp/messages?reference=REF123 opens pre-filtered - the URL other
        // screens and tickets can point at. The table first loads after this, so no extra reload.
        const params = new URLSearchParams(window.location.search);
        const linkedReference = params.get('reference');
        if (!isNullOrUndefined(linkedReference) && linkedReference.trim() !== '') {
            referenceFilter.val(linkedReference.trim());
        }

        // ?preset= mirrors the work-queue tiles so notification emails can land pre-filtered.
        // Values are set before the table's first load AND before tom-select initialises, which
        // adopts the underlying select's value. 'pending' is the odd one out: it opens the
        // approval queue panel (a local list, not a table filter), once loadData has bound it.
        const preset = params.get('preset');
        if (!isNullOrUndefined(preset) && preset.trim() !== '') {
            if (preset.trim() === 'pending') {
                openApprovalQueueOnLoad = true;
            } else {
                helpers.applyPreset(preset.trim(), false);
            }
        }
    },
    initializeDateRangePicker: () => {
        // maxRangeDays is parsed in bindUI (the preset deep links need it first).
        // Identical picker to the RTGS Review queue - the two RTGS screens must feel like one tool.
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
                // The widest window the server accepts - the natural "everything I may export" span.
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
        setup.initializeDataTable();
        events.loadGateStatus();
        events.loadWorkQueueTiles();

        // Row badges: after every draw (page/filter/sort), one batched lookup marks the rows
        // carrying a pending maker-checker action - approvers spot their work without an email.
        $('#stpMessagesDataTable').on('draw.dt', function () {
            events.decoratePendingRows();
        });

        $(document).on('click', '.stp-tile', function () {
            helpers.applyPreset($(this).data('preset'), true);
        });

        // Awaiting approval opens the queue panel instead of filtering — see the tile's comment
        // in messages.html for why this one cannot be a filter preset. A second click closes it.
        $('#tileAwaitingApprovalLink').on('click', function () {
            helpers.toggleApprovalQueue(!isElementVisible('awaitingApprovalPanel'));
        });
        $('#awaitingApprovalCloseBtn').on('click', function () {
            helpers.toggleApprovalQueue(false);
        });

        // Ops keep this tab open all day; refresh the tile counts when they come back to it.
        // Throttled inside loadWorkQueueTiles so rapid alt-tabbing stays free.
        document.addEventListener('visibilitychange', function () {
            if (!document.hidden) {
                events.loadWorkQueueTiles(true);
            }
        });

        // ?preset=pending - the deep link notification emails and tickets can land on.
        if (openApprovalQueueOnLoad) {
            helpers.toggleApprovalQueue(true);
        }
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
            // A hand-tuned filter is no longer the preset a tile promised, so the highlight drops.
            helpers.setActiveTile(null);
            stpMessagesDataTable.ajax.reload();
        });

        // The filter inputs live outside any <form>, so without this Enter silently does nothing —
        // and typing a reference then hitting Enter is the most-repeated action on this page.
        $('#referenceFilter, #accountFilter').on('keydown', function (e) {
            if (e.key === 'Enter') {
                e.preventDefault();
                $('#filterBtn').trigger('click');
            }
        });

        $('#clearFilterBtn').on('click', function () {
            helpers.resetFilters();
            helpers.setActiveTile(null);
            stpMessagesDataTable.ajax.reload();
        });

        // A plain navigation, not an AJAX call - the browser handles the file download, and the
        // server records the export on the audit trail as it hands the file over. The button only
        // exists for holders of STP_MESSAGES_EXPORT (sec:authorize in messages.html).
        $('#exportCsvBtn').on('click', function () {
            // Same guard as the RTGS review queue's download: the export is a date-windowed
            // extract, never "the whole table" - an unbounded sweep of the upstream is exactly
            // the query that times out, and the server refuses it anyway.
            if (!fromDate || !toDate) {
                displayToaster('Warning', `Please select a date range first (max ${maxRangeDays} days)`, 'warning');
                return;
            }

            const params = new URLSearchParams();
            const filters = helpers.activeFilters();
            Object.keys(filters).forEach(key => {
                if (!isNullOrUndefined(filters[key]) && filters[key] !== '') {
                    params.append(key, filters[key]);
                }
            });

            displayToaster('Preparing export', 'Your CSV download will start shortly', 'success');
            window.location.href = `/api/back-office/stp/messages/export?${params.toString()}`;
        });
    }
}

const events = {
    // fromFocus: a tab-refocus refresh — throttled so alt-tabbing every few seconds does not fan
    // five upstream count queries out each time. The initial page load always fetches.
    loadWorkQueueTiles: (fromFocus) => {
        if (fromFocus === true && Date.now() - tilesLoadedAt < 60000) {
            return;
        }
        $.ajax({
            type: 'GET',
            url: '/api/back-office/stp/message-actions/summary',
            success: function (summary) {
                if (isNullOrUndefined(summary)) {
                    return;
                }
                tilesLoadedAt = Date.now();
                $('#tileFailedInbound').text(summary.failedInbound);
                $('#tileAwaitingApproval').text(summary.awaitingApproval);
                $('#tileHeldOutbound').text(summary.heldOutbound);
                $('#tileReceivedToday').text(summary.receivedToday);
                $('#tileSentToday').text(summary.sentToday);
                $('#tileSettledToday').text(summary.settledToday);
                $('#tilesAsAt').text(`as at ${moment().format('HH:mm')}`);
                toggleElementVisibility('workQueueTiles', true);
            },
            error: function () {
                // Triage aid, not a control - the strip stays hidden on a failed read.
            }
        });
    },
    // The checker's own work list. Loaded on every open (never cached) so a request another
    // approver has just decided does not linger here as still-pending work.
    loadApprovalQueue: () => {
        $('#awaitingApprovalList').empty();
        toggleElementVisibility('awaitingApprovalEmpty');
        toggleElementVisibility('awaitingApprovalLoading', true);

        $.ajax({
            type: 'GET',
            url: '/api/back-office/stp/message-actions/pending/list',
            success: function (requests) {
                if (isNullOrUndefined(requests) || requests.length === 0) {
                    toggleElementVisibility('awaitingApprovalEmpty', true);
                    return;
                }

                $('#awaitingApprovalList').html(requests.map(function (request) {
                    const amount = isNullOrUndefined(request.amount)
                        ? '' : formatAmount(request.amount, request.currency);
                    const raised = isNullOrUndefined(request.created)
                        ? '' : moment(request.created).format("DD MMM YYYY HH:mm");
                    const meta = [request.makerName, raised].filter(value => !isNullOrUndefined(value)
                            && String(value).trim() !== '')
                        .map(value => escapeHtml(String(value))).join(' · ');

                    return `<li class="list-group-item">
                                <div class="row align-items-center gx-2">
                                    <div class="col">
                                        <span class="d-block">
                                            <span class="badge bg-soft-secondary text-secondary me-1">${
                                                escapeHtml(humanizeWithAcronyms(request.actionType))}</span>
                                            <code>${escapeHtml(request.paymentReference || '')}</code>
                                            <span class="ms-2 fw-semibold">${escapeHtml(amount)}</span>
                                        </span>
                                        <span class="d-block small text-muted">Requested by ${meta}</span>
                                        <span class="d-block small text-dark">${escapeHtml(request.reason || '')}</span>
                                    </div>
                                    <div class="col-auto">
                                        <a class="btn btn-white btn-sm"
                                           href="/back-office/stp/messages/${escapeHtml(request.swiftMessageId)}">
                                            <i class="bi-eye"></i> Review</a>
                                    </div>
                                </div>
                            </li>`;
                }).join(''));
            },
            error: function (xhr) {
                toggleElementVisibility('awaitingApprovalEmpty', true);
                displayToaster('Request failed',
                    getSafeErrorMessage(xhr, 'Could not load the approval queue'), 'error');
            },
            complete: function () {
                toggleElementVisibility('awaitingApprovalLoading');
            }
        });
    },
    decoratePendingRows: () => {
        if (isNullOrUndefined(stpMessagesDataTable)) {
            return;
        }
        const ids = stpMessagesDataTable.rows({page: 'current'}).data().toArray()
                .map(row => row.id)
                .filter(id => !isNullOrUndefined(id));
        if (ids.length === 0) {
            return;
        }

        $.ajax({
            type: 'GET',
            url: `/api/back-office/stp/message-actions/pending/ids?swiftMessageIds=${encodeURIComponent(ids.join(','))}`,
            success: function (pendingIds) {
                if (isNullOrUndefined(pendingIds) || pendingIds.length === 0) {
                    return;
                }
                stpMessagesDataTable.rows({page: 'current'}).every(function () {
                    const row = this.data();
                    if (pendingIds.includes(row.id)) {
                        const statusCell = $(this.node()).find('td.stp-status-col');
                        // Idempotent across redraw races - one badge per row, never two.
                        if (statusCell.find('.stp-pending-chip').length === 0) {
                            statusCell.append(`<span class="badge bg-soft-warning text-warning ms-1 stp-pending-chip"
                                    title="A maker-checker action is awaiting approval">
                                    <span class="legend-indicator bg-warning"></span>ACTION PENDING</span>`);
                        }
                    }
                });
            },
            error: function () {
                // Decoration only - rows stay legible without the chips.
            }
        });
    },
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
                // "Queued outbound" is only meaningful while the gate is closed - reveal it in
                // lockstep with the strip rather than showing a noise count on a business day.
                toggleElementVisibility('tileHeldOutboundCol', true);

                // The table has already drawn by the time this read returns, so its badges were
                // built with gateClosed = false. Set the flag, then redraw so every PENDING
                // outbound row says "(held)". The extra fetch is paid ONLY on a non-business day -
                // a business day returns above and never reaches here.
                gateClosed = true;
                if (!isNullOrUndefined(stpMessagesDataTable)) {
                    stpMessagesDataTable.ajax.reload(null, false);
                }
            },
            error: function () {
                // Information, not a control - a failed read stays silent rather than toasting on page open.
            }
        });
    }
}

const helpers = {
    // Shared by #clearFilterBtn and applyPreset - resets every filter EXCEPT the table reload,
    // which each caller drives on its own terms (clear always reloads; a preset reload is
    // conditional on its own `reload` argument).
    resetFilters: () => {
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
    },
    // One tile = one saved filter set. reload=false during page bootstrap (the table has not
    // loaded yet); true when a tile is clicked.
    applyPreset: (preset, reload) => {
        const setSelect = (id, value) => {
            const select = document.getElementById(id);
            if (isNullOrUndefined(select)) {
                return;
            }
            select.value = value;
            if (select.tomselect) {
                select.tomselect.setValue(value, true);
            }
        };

        // Any reference/account/date filter left over from a prior search must not silently
        // intersect with the preset (e.g. "Settled today"'s date range narrowing a later
        // "Failed inbound" click to near-zero rows). Direction/status get reset here too, then
        // immediately overwritten below by the preset's own values.
        helpers.resetFilters();

        const today = moment().format('YYYY-MM-DD');
        const setDateRange = (from, to) => {
            fromDate = from;
            toDate = to;
            $('#dateRangeFilter').val(`${from} - ${to}`);
        };
        switch (preset) {
            case 'failed-inbound':
                setSelect('directionFilter', 'INBOUND');
                setSelect('statusFilter', 'FAILED,ERROR');
                // Same window as the tile's count (both derive from the one range-cap setting):
                // failures older than this are history nobody will repair, not work.
                setDateRange(moment().subtract(maxRangeDays - 1, 'days').format('YYYY-MM-DD'), today);
                break;
            case 'held':
                setSelect('directionFilter', 'OUTBOUND');
                setSelect('statusFilter', 'PENDING');
                break;
            case 'received-today':
                setSelect('directionFilter', 'INBOUND');
                setSelect('statusFilter', 'ALL');
                setDateRange(today, today);
                break;
            case 'sent-today':
                setSelect('directionFilter', 'OUTBOUND');
                setSelect('statusFilter', 'SUBMITTED');
                setDateRange(today, today);
                break;
            case 'settled-today':
                setSelect('directionFilter', 'ALL');
                setSelect('statusFilter', 'SETTLED');
                setDateRange(today, today);
                break;
            default:
                return;
        }

        helpers.setActiveTile(preset);
        if (reload && !isNullOrUndefined(stpMessagesDataTable)) {
            stpMessagesDataTable.ajax.reload();
        }
    },
    // The lit tile is the one whose preset the table currently shows; null when the filters are
    // hand-tuned (Filter/Clear/Enter) and no tile's promise holds any more.
    setActiveTile: (preset) => {
        $('.stp-tile').removeClass('stp-tile-active');
        if (!isNullOrUndefined(preset)) {
            $(`.stp-tile[data-preset="${preset}"]`).addClass('stp-tile-active');
        }
    },
    // The approval queue panel - shown/hidden by the Awaiting-approval tile and its close button.
    // Reloads on every open so a just-decided request never lingers as still-pending work.
    toggleApprovalQueue: (show) => {
        toggleElementVisibility('awaitingApprovalPanel', show);
        $('#tileAwaitingApprovalLink').attr('aria-expanded', String(show === true));
        if (show) {
            events.loadApprovalQueue();
        }
    },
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
    // Badges come from stp-common.js (stpBadges) — the list and the detail page must never
    // describe the same message differently, so the rendering lives in one shared place.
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
                return stpBadges.directionBadge(data) || '<span class="text-muted">-</span>';
            }
        },
        {
            data: 'paymentReference',
            render: function (data) {
                // The copy button saves the round trip through the details page - ops paste :20:
                // references into TrustLink and core-banking screens all day.
                return isNullOrUndefined(data)
                    ? '<span class="text-muted">-</span>'
                    : `<code>${escapeHtml(data)}</code><a href="javascript:;"
                        class="copy-id-btn link-secondary ms-1" title="Copy reference"
                        aria-label="Copy reference"><i class="bi-clipboard"></i></a>`;
            },
            // data-copy-value is set with .attr() AFTER the HTML is parsed: escapeHtml() leaves
            // quotes alone, so a quote inside the upstream reference would otherwise break out
            // of the attribute.
            createdCell: function (td, cellData) {
                $(td).find('.copy-id-btn').attr('data-copy-value', cellData);
            }
        },
        {
            data: 'amount',
            className: 'text-end text-nowrap fw-semibold',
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
            // Named class, not a positional index - decoratePendingRows() targets this column by
            // class so a future column reorder can't silently misplace the pending chip.
            className: 'stp-status-col',
            render: function (data, type, row) {
                return stpBadges.statusBadge(data, row.direction, row.resubmitCount, gateClosed)
                    || '<span class="text-muted">-</span>';
            }
        },
        {
            data: 'id',
            render: function (data) {
                // A real link, not a button: ops open messages in new tabs beside TrustLink/SWIFT
                // screens, and the URL is what gets pasted into tickets.
                return `<a class="btn btn-white btn-sm" href="/back-office/stp/messages/${escapeHtml(data)}">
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
