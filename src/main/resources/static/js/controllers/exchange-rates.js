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
                                    const wrapper = $('<div class="d-flex align-items-center justify-content-center">');
                                    const img = $('<img class="avatar avatar-l avatar-4x3 me-2">')
                                        .attr('src', getFlagByCurrency(oData.currencyId))
                                        .attr('alt', oData.currencyId + '-flag');
                                    const span = $('<span class="h5 text-inherit text-dark">')
                                        .text(getDisplayText(oData.currencyId));
                                    wrapper.append(img).append(span);
                                    $(nTd).empty().append(wrapper);
                                }
                            },
                            {
                                "data": "buyRate",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.buyRate, null, 4));
                                }
                            },
                            {
                                "data": "midRate",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.midRate, null, 4));
                                }
                            },
                            {
                                "data": "sellRate",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.sellRate, null, 4));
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
                    HSCore.components.HSDatatables.init($('#exchangeRatesDataTable'), getDefaultDatatableOptions());
                }
            },
            error: function (xhr, status, error) {
                displayToaster('Failed to get data', getSafeErrorMessage(xhr, 'Unable to load exchange rates'), 'error');
                HSCore.components.HSDatatables.init($('#exchangeRatesDataTable'), getDefaultDatatableOptions());
            }
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.loadData();
});
