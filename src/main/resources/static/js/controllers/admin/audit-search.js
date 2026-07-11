let auditLogsDataTable;
let dateRangeFilter, categoryFilter, actionFilter, resultFilter, clearFiltersBtn, exportCsvBtn;

// The chosen window, in the format the API takes. Null means "no range chosen" — the server then
// defaults to the last week rather than the whole table.
let fromDate = null;
let toDate = null;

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
            const itemId = $(this).attr('data-item-id');
            events.getAuditRecord(itemId);
        });

        exportCsvBtn.on('click', function () {
            events.exportCsv();
        });
    }
}

const events = {
    getAuditRecord: (id) => {
        $.ajax({
            type: 'GET',
            url: `/api/admin/audit/${id}`,
            success: function (response) {
                if (isNullOrUndefined(response)) {
                    displayToaster('Request failed', 'Audit record could not be loaded', 'error');
                    return;
                }
                helpers.renderAuditDetails(response);
                $('#auditDetailsModal').modal('show');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong loading the audit record');
                displayToaster('Request failed', message, 'error');
            }
        });
    },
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
        result: resultFilter.val()
    }),
    resultBadge: (result) => {
        const styles = {
            SUCCESS: 'bg-soft-success text-success',
            FAILURE: 'bg-soft-danger text-danger',
            DENIED: 'bg-soft-warning text-warning'
        };
        const style = styles[result] || 'bg-soft-secondary text-secondary';
        return `<span class="badge ${style}">${escapeHtml(result)}</span>`;
    },
    renderAuditDetails: (record) => {
        $('#auditDetailWhen').text(record.created ? moment(record.created).format("DD MMM YYYY HH:mm") : '—');
        $('#auditDetailAction').text(record.action ? record.action.replaceAll('_', ' ') : '—');
        $('#auditDetailCategory').text(record.category ? record.category.replaceAll('_', ' ') : '—');
        $('#auditDetailResult').html(helpers.resultBadge(record.result));
        $('#auditDetailUser').text(record.userFullName
            ? `${record.userFullName} (${record.username || '—'})`
            : (record.username || '—'));
        $('#auditDetailClient').text(record.participantName || '—');
        $('#auditDetailResource').text(record.resourceType
            ? `${record.resourceType} ${record.resourceId || ''}`.trim()
            : (record.resourceId || '—'));
        $('#auditDetailIpAddress').text(record.ipAddress || '—');
        $('#auditDetailUserAgent').text(record.userAgent || '—');
        $('#auditDetailSession').text(record.sessionId || '—');
        $('#auditDetailFailureReason').text(record.failureReason || '—');

        // Details is JSON built by the server. Pretty-print it when it parses; show it verbatim when it
        // does not — never let a malformed record blank the whole modal. .text() throughout, so an
        // attacker-influenced value (a spoofed user agent, a crafted narration) cannot inject markup.
        let details = 'No further details recorded for this action.';
        if (record.details) {
            try {
                details = JSON.stringify(JSON.parse(record.details), null, 2);
            } catch (e) {
                details = record.details;
            }
        }
        $('#auditDetailDetails').text(details);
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
                // .text(), not .html() — a failed-login row carries whatever username was TYPED at the
                // login box, which is attacker-controlled.
                $(nTd).text(oData.userFullName || oData.username || '—');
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
                return helpers.resultBadge(data);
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
    setup.loadData();
    setup.initializeDateRange();
    setup.onFilterChange();
    setup.onClickEvents();
});
