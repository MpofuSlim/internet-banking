let auditLogsDataTable;
let dateRangeFilter, categoryFilter, actionFilter, resultFilter, clearFiltersBtn, exportCsvBtn;

// The chosen window, in the format the API takes. Null means "no range chosen" — the server then
// defaults to the last week rather than the whole table.
let fromDate = null;
let toDate = null;

// An exact-match scope handed over in the URL — "show me this client", "this user", "this payment".
// It is NOT one of the dropdowns: it rides along with every request and is cleared by its own chip, so
// an investigator can change category or date without losing the subject they are investigating.
let scope = {participantId: null, userId: null, resourceId: null};

const setup = {
    bindUI: () => {
        dateRangeFilter = $('#dateRangeFilter');
        categoryFilter = $('#categoryFilter');
        actionFilter = $('#actionFilter');
        resultFilter = $('#resultFilter');
        clearFiltersBtn = $('#clearFiltersBtn');
        exportCsvBtn = $('#exportCsvBtn');
    },
    initializeDateRange: () => {
        // Same control the RTGS and telegraphic-transfer queues use. maxSpan is the server's 30-day
        // search cap made visible: the picker simply will not offer a window that would be rejected.
        dateRangeFilter.daterangepicker({
            autoUpdateInput: false,
            maxSpan: {days: 30},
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

        dateRangeFilter.on('apply.daterangepicker', function (ev, picker) {
            $(this).val(picker.startDate.format('YYYY-MM-DD') + ' - ' + picker.endDate.format('YYYY-MM-DD'));
            fromDate = picker.startDate.format('YYYY-MM-DD');
            toDate = picker.endDate.format('YYYY-MM-DD');
            auditLogsDataTable.ajax.reload();
        });

        dateRangeFilter.on('cancel.daterangepicker', function () {
            $(this).val('');
            fromDate = null;
            toDate = null;
            auditLogsDataTable.ajax.reload();
        });
    },
    loadData: () => {
        setup.initializeDataTable();
    },
    initializeDataTable: () => {
        initServerSideDataTable(
            '#auditLogsDataTable',
            '/api/admin/audit/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                pageLength: 50,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'},
                // The filters ride along with every request the table makes — paging and searching
                // keep the filter set the user chose.
                extraData: () => helpers.filters()
            }
        );
        auditLogsDataTable = $('#auditLogsDataTable').DataTable();
    },
    onFilterChange: () => {
        $('#categoryFilter, #actionFilter, #resultFilter').on('change', function () {
            auditLogsDataTable.ajax.reload();
        });

        clearFiltersBtn.on('click', function () {
            dateRangeFilter.val('');
            fromDate = null;
            toDate = null;

            // The three dropdowns are tom-selects: setting the underlying <select>'s value leaves the
            // rendered control showing the old choice, so clear the instance, not the element.
            [categoryFilter, actionFilter, resultFilter].forEach(function (filter) {
                const tomSelectInstance = filter[0]?.tomselect;
                if (tomSelectInstance) {
                    tomSelectInstance.clear();
                } else {
                    filter.val('');
                }
            });

            auditLogsDataTable.ajax.reload();
        });
    },
    onClickEvents: () => {
        $(document).on('click', '.viewAuditDetails', function () {
            AuditDetails.open($(this).attr('data-item-id'));
        });

        exportCsvBtn.on('click', function () {
            events.exportCsv();
        });

        $('#clearScopeBtn').on('click', function () {
            helpers.clearScope();
        });
    },
    /**
     * Applies a filter handed over in the URL, so the dashboard's numbers can be a way IN rather than
     * a dead end: "17 failed sign-ins" links here already filtered to them. Runs BEFORE the table is
     * built, so the first request carries the filter instead of loading everything and re-querying.
     */
    applyFiltersFromUrl: () => {
        const params = new URLSearchParams(window.location.search);

        // The subject of the investigation: which client, user or resource. Carried on every request and
        // shown as a chip, because a filtered list that does not say it is filtered is a lie.
        scope.participantId = params.get('participantId');
        scope.userId = params.get('userId');
        scope.resourceId = params.get('resourceId');
        helpers.renderScope(params.get('scopeLabel'));

        const from = params.get('fromDate');
        const to = params.get('toDate');
        if (from && to) {
            fromDate = from;
            toDate = to;
            dateRangeFilter.val(`${from} - ${to}`);
        }

        // The three dropdowns are tom-selects: setting the underlying <select> leaves the rendered
        // control showing its placeholder, so the instance is what has to be told.
        const dropdowns = {category: categoryFilter, action: actionFilter, result: resultFilter};
        Object.keys(dropdowns).forEach(function (key) {
            const value = params.get(key);
            if (!value) {
                return;
            }
            const filter = dropdowns[key];
            const tomSelectInstance = filter[0]?.tomselect;
            if (tomSelectInstance) {
                // NOT silent: the theme clears a no-search dropdown's placeholder on tom-select's own
                // 'change' event, and a silent set never fires it — leaving the value glued to the
                // placeholder ("DENIEDAll results"). Runs before the table is built and before the
                // change handlers are bound, so the event costs nothing.
                tomSelectInstance.setValue(value);
            } else {
                filter.val(value);
            }
        });
    }
}

const events = {
    exportCsv: () => {
        // A plain link, not an AJAX call — the browser handles the file download, and the server
        // records the export as it hands the file over.
        const params = new URLSearchParams();
        const filters = helpers.filters();
        Object.keys(filters).forEach(key => {
            if (filters[key]) {
                params.append(key, filters[key]);
            }
        });
        const search = $('#datatableSearch').val();
        if (search) {
            params.append('search', search);
        }

        displayToaster('Preparing export', 'Your CSV download will start shortly', 'success');
        window.location.href = `/api/admin/audit/export?${params.toString()}`;
    }
}

const helpers = {
    filters: () => ({
        fromDate: fromDate,
        toDate: toDate,
        category: categoryFilter.val(),
        action: actionFilter.val(),
        result: resultFilter.val(),
        participantId: scope.participantId,
        userId: scope.userId,
        resourceId: scope.resourceId
    }),
    /**
     * The scope chip. `scopeLabel` is only ever DISPLAY text (the client's name); what the server
     * actually filters on is the separate participantId/userId/resourceId, so a doctored label cannot
     * change or widen what comes back — at worst it mislabels the searcher's own screen.
     */
    renderScope: (label) => {
        const activeScope = scope.participantId || scope.userId || scope.resourceId;

        if (!activeScope) {
            toggleElementVisibility('auditScopeBar');
            return;
        }

        const what = scope.participantId ? 'client' : (scope.userId ? 'user' : 'resource');
        $('#auditScopeText').text(`Showing the audit trail for one ${what}: ${label || activeScope}`);
        toggleElementVisibility('auditScopeBar', true);
    },
    clearScope: () => {
        scope = {participantId: null, userId: null, resourceId: null};
        toggleElementVisibility('auditScopeBar');

        // Take it out of the address bar too, or a refresh silently re-applies what was just cleared.
        const url = new URL(window.location.href);
        ['participantId', 'userId', 'resourceId', 'scopeLabel'].forEach(key => url.searchParams.delete(key));
        window.history.replaceState({}, '', url);

        auditLogsDataTable.ajax.reload();
    },
    tableColumns: () => [
        {
            data: 'created',
            render: function (data) {
                // Kept on one line: left to wrap, "11 Jul 2026 23:29" breaks into three, and a column
                // of three-line timestamps is the first thing that makes this table hard to scan.
                return data
                    ? `<span class="text-nowrap">${moment(data).format("DD MMM YYYY HH:mm")}</span>`
                    : '—';
            }
        },
        {
            data: 'username',
            fnCreatedCell: function (nTd, sData, oData) {
                // A failed-login row carries whatever username was TYPED at the login box — attacker-
                // controlled, unbounded, and with no spaces to wrap on. Rendered whole, one such cell
                // drags the whole table past the viewport (and overflows the mobile card). Same fix as
                // the Resource column: show enough to read, keep the full value on the title and one
                // click away in the details modal. .text(), never .html() — the value is hostile.
                const name = oData.userFullName || oData.username || '';
                $(nTd).attr('title', name)
                    .text(name ? truncateString(name, 40) : '—');
            }
        },
        {
            data: 'action',
            render: function (data) {
                return data ? escapeHtml(data.replaceAll('_', ' ')) : '—';
            }
        },
        {
            data: 'category',
            render: function (data) {
                return data ? escapeHtml(data.replaceAll('_', ' ')) : '—';
            }
        },
        {
            data: 'result',
            render: function (data) {
                return AuditDetails.resultBadge(data);
            }
        },
        {
            data: 'resourceType',
            fnCreatedCell: function (nTd, sData, oData) {
                if (!oData.resourceType && !oData.resourceId) {
                    $(nTd).text('—');
                    return;
                }

                // What a reader can actually use: the KIND of thing, and just enough of the id to match
                // it against another record. A full UUID wraps to three lines and is unreadable either
                // way — the whole id is one click away in the details modal, and on the title attribute.
                const shortId = truncateString(oData.resourceId || '', 8);
                $(nTd).attr('title', oData.resourceId || '')
                    .text(`${oData.resourceType || ''} ${shortId}`.trim());
            }
        },
        {
            data: 'ipAddress',
            render: function (data) {
                return data ? escapeHtml(data) : '—';
            }
        },
        {
            data: 'id',
            render: function (data) {
                return `
                    <div class="account-actions">
                        <button type="button" class="btn btn-sm btn-soft-secondary viewAuditDetails"
                                data-item-id="${escapeHtml(data)}">
                            <i class="bi-eye me-1"></i> View
                        </button>
                    </div>
                `;
            }
        }
    ]
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeDateRange();
    // Before the table: the filter from the URL has to ride on the table's FIRST request.
    setup.applyFiltersFromUrl();
    setup.loadData();
    setup.onFilterChange();
    setup.onClickEvents();
});
