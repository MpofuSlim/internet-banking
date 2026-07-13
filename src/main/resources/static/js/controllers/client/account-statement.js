let statementReferenceInput;

// Statement entries carry a `type` of "Debit" / "Credit" (or "" for balance lines
// such as Opening Balance). Case/whitespace tolerant, so one place owns the check.
function isStatementEntryOfType(type, expected) {
    return String(type || '').trim().toLowerCase() === expected.toLowerCase();
}

// Balance lines (Opening / Closing Balance) carry no reference — the API sends "-".
// Treat that (and null / the "- - -" placeholder) as blank so the mobile card can
// drop the empty "Ref" line instead of printing "Ref -".
function isBlankStatementReference(reference) {
    const value = String(reference == null ? '' : reference).trim();
    return value === '' || value === '-' || value === '- - -';
}

const setup = {
    bindUI: () => {
        statementReferenceInput = $('#statementReference');
    },
    dateTimeFilter: () => {
        $('#js-daterangepicker-predefined').daterangepicker({
            startDate: moment().subtract(7, 'days'),
            endDate: moment().subtract(1, 'days'),
            minYear: 2022,
            maxYear: parseInt(moment().format('YYYY'), 10),
            maxDate: moment(),
            maxSpan: {
                days: 30
            },
            ranges: {
                'Today': [moment(), moment()],
                'Yesterday': [moment().subtract(1, 'days'), moment().subtract(1, 'days')],
                'Last 7 Days': [moment().subtract(7, 'days'), moment().subtract(1, 'days')],
                'Last 30 Days': [moment().subtract(30, 'days'), moment().subtract(1, 'days')],
                'This Month': [moment().startOf('month'), moment()],
                'Last Month': [moment().subtract(1, 'month').startOf('month'), moment().subtract(1, 'month').endOf('month')]
            }
        }, helpers.dateFilterCallBack);
        helpers.dateFilterCallBack(moment().subtract(7, 'days'), moment().subtract(1, 'days'));
    },
    onClickEvents: () => {
        $(document).on('click', '.exportPdfStatement', function () {
            events.downloadStatementReport('PDF')
        });

        $(document).on('click', '.exportCsvStatement', function () {
            events.downloadStatementReport('CSV')
        });
    },
    initializeUtils: () => {
        HSCore.components.HSTomSelect.init('.js-select')
    }
}

const events = {
    loadTableData: (startDate, endDate) => {

        let url = `/api/client/${clientId}/account/${accountId}/statement`;
        if (!isNullOrUndefined(startDate) && !isNullOrUndefined(endDate)) {
            url = `${url}/${startDate}/${endDate}`
        }

        if ($.fn.dataTable.isDataTable('#statementDataTable')) {
            $('#datatablePagination').find('div').remove();
        }

        const customOptions = {
            "ajax": {
                "url": url,
                "method": "GET",
                dataSrc: function(response) {
                    statementReferenceInput.val(response.reference)
                    return response.transactions;
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to load statement.');
                    displayToaster('Failed to get data', message, 'error');
                    HSCore.components.HSDatatables.init($('#statementDataTable'), getDefaultDatatableOptions());
                }
            },
            pagination: "datatablePagination",
            // Client-side table (not initServerSideDataTable), so reflow into mobile
            // cards ourselves on each draw. A statement is a ledger, not a list of
            // independent rows, so we add `statement-cards` too — custom.css tunes the
            // generic card into a compact ledger row (amount + running balance lead,
            // no dead debit/credit line) instead of six stacked label→value lines.
            drawCallback: function () {
                applyMobileCardLabels('#statementDataTable');
                document.querySelector('#statementDataTable')?.classList.add('statement-cards');
            },
            "info": {
                "totalQty": "#datatableWithPaginationInfoTotalQty"
            },
            columns: [
                {
                    "data": "transactionDate",
                    render: function (data, type, row) {
                        if (type === "sort" || type === "type") {
                            return data;
                        }
                        return moment(data).format("DD MMM YYYY HH:mm");
                    }
                },
                {
                    "data": "narration",
                    fnCreatedCell: function (nTd, sData, oData) {
                        $(nTd).html(escapeHtml(getDisplayText(oData.narration)));
                    }
                },
                {
                    "data": "reference",
                    fnCreatedCell: function (nTd, sData, oData) {
                        $(nTd).html(escapeHtml(getDisplayText(oData.reference)));
                        // Drop the reference line on the mobile card when there's nothing
                        // to show (balance lines); desktop keeps the column cell.
                        if (isBlankStatementReference(oData.reference)) {
                            $(nTd).addClass('stmt-blank-ref');
                        }
                    }
                },
                {
                    "data": "debitAmount",
                    fnCreatedCell: function (nTd, sData, oData) {
                        $(nTd).html(getFullStatementAmountDisplay(oData.debitAmount, null, 'DR'));
                        // Each entry declares its nature via `type` ("Debit" / "Credit", or ""
                        // for balance lines). The API still sends 0.00 on the side that doesn't
                        // apply, so BOTH cells render a value. Tag the non-applicable side so the
                        // mobile ledger card hides it and shows only the real movement (desktop
                        // keeps both columns). Opening Balance (type "") hides both.
                        if (!isStatementEntryOfType(oData.type, 'Debit')) {
                            $(nTd).addClass('stmt-zero-amount');
                        }
                    }
                },
                {
                    "data": "creditAmount",
                    fnCreatedCell: function (nTd, sData, oData) {
                        $(nTd).html(getFullStatementAmountDisplay(oData.creditAmount, null, 'CR'));
                        if (!isStatementEntryOfType(oData.type, 'Credit')) {
                            $(nTd).addClass('stmt-zero-amount');
                        }
                    }
                },
                {
                    "data": "balance",
                    fnCreatedCell: function (nTd, sData, oData) {
                        $(nTd).html(getFullStatementAmountDisplay(oData.balance, null, 'CR'));
                    }
                }
            ]
        };
        const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
        HSCore.components.HSDatatables.init($('#statementDataTable'), dataTableOptions);
    },
    downloadStatementReport: (reportType) => {
        let url = `/api/client/${clientId}/account/${accountId}/statement/${statementReferenceInput.val()}/download/${reportType}`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            displayToaster('Download blocked', 'Please allow pop-ups for this site to download your statement', 'warning');
        }
    }
}


const helpers = {
    dateFilterCallBack: (startDateOb, endDateOb) => {
        $('#js-daterangepicker-predefined .js-daterangepicker-predefined-preview')
            .html(startDateOb.format('DD MMM YYYY') + ' - ' + endDateOb.format('DD MMM YYYY'));

        const startDate = startDateOb.format('YYYY-MM-DD');
        const endDate = endDateOb.format('YYYY-MM-DD');
        events.loadTableData(startDate, endDate);
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeUtils();
    setup.dateTimeFilter();
    setup.onClickEvents();
});
