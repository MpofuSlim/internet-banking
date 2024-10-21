const setup = {
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: "/api/client/transaction/all",
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    const customOptions = {
                        data: response,
                        pagination: "datatablePagination",
                        "columnDefs": [{
                            "targets": [6],
                            "orderable": false
                        }],
                        "info": {
                            "totalQty": "#datatableWithPaginationInfoTotalQty"
                        },
                        columns: [
                            {
                                "data": "created",
                                render: function (data, type, row) {
                                    if (type === "sort" || type === "type") {
                                        return data;
                                    }
                                    return moment(data).format("DD MMM YYYY HH:mm");
                                }
                            },
                            {
                                "data": "sourceAccount",
                            },
                            {
                                "data": "type",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(toTitleCase(`${oData.extendedType} ${oData.type}`));
                                }
                            },
                            {
                                "data": "beneficiaryName"
                            },
                            {
                                "data": "amount",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(formatAmount(oData.amount, oData.currency));
                                }
                            },
                            {
                                "data": "narration"
                            },

                            {
                                "data": "status",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(getTranDisplayBadge(oData.status, oData.status, oData.responseCode));
                                }
                            },
                            {
                                "data": "id",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html("<a class='btn btn-white btn-sm'" +
                                        " href='/transactions/" + oData.id + "'><i" +
                                        " class='bi-eye'></i> View</a>");
                                }
                            }
                        ]
                    };
                    const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                    HSCore.components.HSDatatables.init($('#clientTransactionDataTable'), dataTableOptions);
                } else {
                    HSCore.components.HSDatatables.init($('#clientTransactionDataTable'), {});
                }
            },
            error: function (response) {
                HSCore.components.HSDatatables.init($('#clientTransactionDataTable'), {});
            }
        });
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
