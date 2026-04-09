let transactionDataTableInstance;

const setup = {
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        const columns = [
            {
                data: "created",
                render: function (data) {
                    return moment(data).format("DD MMM YYYY HH:mm");
                }
            },
            {
                data: "sourceAccount"
            },
            {
                data: "type",
                render: function (data, type, row) {
                    if (data === 'UTILITY' && (row.provider === 'Econet' || row.provider === 'NetOne')) {
                        return 'Airtime Purchase';
                    }
                    if (data === 'UTILITY' && row.provider === 'ZIMRA') {
                        return row.providerProduct === 'DOMESTIC_TAX' ? 'ZIMRA Domestic Tax' : 'ZIMRA Customs Duty';
                    }
                    return toTitleCase(`${row.extendedType} ${data}`);
                }
            },
            {
                data: "beneficiaryName",
                fnCreatedCell: function (nTd, sData, oData) {
                    var name = oData.type === 'UTILITY' ? oData.provider : oData.beneficiaryName;
                    $(nTd).html(truncateString(name, 15));
                }
            },
            {
                data: "amount",
                render: function (data, type, row) {
                    return formatAmount(data, row.currency);
                }
            },
            {
                data: "narration",
                fnCreatedCell: function (nTd, sData, oData) {
                    $(nTd).html(truncateString(oData.narration, 20));
                }
            },
            {
                data: "status",
                render: function (data, type, row) {
                    return getTranDisplayBadge(data, data, row.responseCode);
                }
            },
            {
                data: "id",
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/transactions/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        transactionDataTableInstance = initServerSideDataTable(
            '#clientTransactionDataTable',
            '/api/client/transaction/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                }
            }
        );
    },
    reloadTableData: () => {
        if (transactionDataTableInstance) {
            transactionDataTableInstance.ajax.reload(null, false);
        }
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
