let statementDataTable;
let statementReferenceInput;

const setup = {
    bindUI: () => {
        statementDataTable = $('#statementDataTable');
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
                days: 31
            },
            ranges: {
                'Today': [moment(), moment()],
                'Yesterday': [moment().subtract(1, 'days'), moment().subtract(1, 'days')],
                'Last 7 Days': [moment().subtract(7, 'days'), moment().subtract(1, 'days')],
                'Last 30 Days': [moment().subtract(30, 'days'), moment().subtract(1, 'days')],
                'This Month': [moment().startOf('month'), moment()],
                'Last Month': [moment().subtract(1, 'month').startOf('month'), moment().subtract(1, 'month').endOf('month')],
                'Last 3 Months': [moment().subtract(3, 'month').startOf('month'), moment().subtract(1, 'month').endOf('month')],
                'Last 6 Months': [moment().subtract(6, 'month').startOf('month'), moment().subtract(1, 'month').endOf('month')],
                'Last 12 Months': [moment().subtract(12, 'month').startOf('month'), moment().subtract(1, 'month').endOf('month')]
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
    }
}

const events = {
    loadTableData: (startDate, endDate) => {

        let url = `/api/client/${clientId}/account/${accountId}/statement`;
        if (!isNullOrUndefined(startDate) && !isNullOrUndefined(endDate)) {
            url = `${url}/${startDate}/${endDate}`
        }

        $.ajax({
            type: "GET",
            url: url,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    statementReferenceInput.val(response.reference);
                    const customOptions = {
                        data: response.transactions,
                        pagination: "datatablePagination",
                        "info": {
                            "totalQty": "#datatablePaginationTotalQty"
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
                                "data": "narration"
                            },
                            {
                                "data": "reference",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(getDisplayText(oData.reference));
                                }
                            },
                            {
                                "data": "debitAmount",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(getFullStatementAmountDisplay(oData.debitAmount, null, 'DR'));
                                }
                            },
                            {
                                "data": "creditAmount",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(getFullStatementAmountDisplay(oData.creditAmount, null, 'CR'));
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

                    const datatable = HSCore.components.HSDatatables.getItem(0)

                    $('.js-datatable-filter').on('change', function () {
                        var $this = $(this),
                            elVal = $this.val(),
                            targetColumnIndex = $this.data('target-column-index');

                        if (elVal === 'null') elVal = ''

                        datatable.column(targetColumnIndex).search(elVal).draw();
                    });
                } else {
                    HSCore.components.HSDatatables.init($('#statementDataTable'), getDefaultDatatableOptions());
                }
            },
            error: function (xhr, status, error) {
                displayToaster('Failed to get data', error, 'error');
                HSCore.components.HSDatatables.init($('#statementDataTable'), getDefaultDatatableOptions());
            }
        });
    },
    downloadStatementReport: (reportType) => {
        let url = `/api/client/${clientId}/account/${accountId}/statement/${statementReferenceInput.val()}/download/${reportType}`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    }
}


const helpers = {
    dateFilterCallBack: (startDateOb, endDateOb) => {
        $('#js-daterangepicker-predefined .js-daterangepicker-predefined-preview')
            .html(startDateOb.format('MMM D') + ' - ' + endDateOb.format('MMM D, YYYY'));

        const startDate = startDateOb.format('YYYY-MM-DD');
        const endDate = endDateOb.format('YYYY-MM-DD');
        events.loadTableData(startDate, endDate);
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.dateTimeFilter();
    setup.onClickEvents();
});
