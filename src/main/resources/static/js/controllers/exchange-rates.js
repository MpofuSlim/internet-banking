let exchangeRatesDataTable;

const setup = {
    bindUI: () => {
        exchangeRatesDataTable = $('#exchangeRatesDataTable');
    },
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: "/api/exchange-rates",
            success: function (response) {
                if (!isNullOrUndefined(response)) {

                    const customOptions = {
                        data: response,
                        columns: [
                            {
                                "data": "currencyId",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(getDisplayText(oData.currencyId));
                                }
                            },
                            {
                                "data": "buyRate",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.buyRate));
                                }
                            },
                            {
                                "data": "midRate",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.midRate));
                                }
                            },
                            {
                                "data": "sellRate",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.sellRate));
                                }
                            },
                            {
                                "data": "updated",
                                render: function (data, type, row) {
                                    if (type === "sort" || type === "type") {
                                        return data;
                                    }
                                    return moment(data).format("DD MMM YYYY HH:mm");
                                }
                            }
                        ]
                    };

                    const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                    HSCore.components.HSDatatables.init($('#exchangeRatesDataTable'), dataTableOptions);

                    const datatable = HSCore.components.HSDatatables.getItem(0)

                    $('.js-datatable-filter').on('change', function () {
                        var $this = $(this),
                            elVal = $this.val(),
                            targetColumnIndex = $this.data('target-column-index');

                        if (elVal === 'null') elVal = ''

                        datatable.column(targetColumnIndex).search(elVal).draw();
                    });
                } else {
                }
            },
            error: function (xhr, status, error) {
                displayToaster('Failed to get data', error, 'error');
                HSCore.components.HSDatatables.init($('#exchangeRatesDataTable'), getDefaultDatatableOptions());
            }
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.loadData();
});
