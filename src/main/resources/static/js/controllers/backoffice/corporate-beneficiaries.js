const setup = {
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/back-office/client/${clientId}/beneficiary/all`,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    const customOptions = {
                        data: response,
                        pagination: "datatablePagination",
                        "info": {
                            "totalQty": "#datatableWithPaginationInfoTotalQty"
                        },
                        columns: [
                            {"data": "name"},
                            {"data": "accountNumber"},
                            {
                                "data": "currency",
                                render: function (data) {
                                    return data ? data : '-';
                                }
                            },
                            {"data": "accountName"},
                            {
                                "data": "bankName",
                                render: function (data) {
                                    return data ? data : '-';
                                }
                            },
                            {
                                "data": "type",
                                fnCreatedCell: function (nTd, sData) {
                                    var badgeClass = sData === 'INTERNAL_TRANSFER' ? 'bg-soft-info text-info' : 'bg-soft-warning text-warning';
                                    var label = sData.replaceAll('_', ' ');
                                    $(nTd).html('<span class="badge ' + badgeClass + '">' + label + '</span>');
                                }
                            },
                            {
                                "data": "status",
                                fnCreatedCell: function (nTd, sData) {
                                    var statusMap = {
                                        'INITIATED': 'bg-soft-primary text-primary',
                                        'PARTIALLY_APPROVED': 'bg-soft-info text-info',
                                        'ACTIVE': 'bg-soft-success text-success',
                                        'REJECTED': 'bg-soft-danger text-danger',
                                        'CANCELLED': 'bg-soft-secondary text-secondary'
                                    };
                                    var badgeClass = statusMap[sData] || 'bg-soft-secondary text-secondary';
                                    var label = sData.replaceAll('_', ' ');
                                    $(nTd).html('<span class="badge ' + badgeClass + '">' + label + '</span>');
                                }
                            },
                            {
                                "data": "created",
                                render: function (data, type) {
                                    if (type === "sort" || type === "type") return data;
                                    return data ? moment(data).format("DD MMM YYYY HH:mm") : '-';
                                }
                            },
                            {
                                "data": "lastUsed",
                                render: function (data, type) {
                                    if (type === "sort" || type === "type") return data;
                                    return data ? moment(data).format("DD MMM YYYY HH:mm") : 'Never';
                                }
                            }
                        ]
                    };
                    const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                    HSCore.components.HSDatatables.init($('#clientBeneficiariesDataTable'), dataTableOptions);
                } else {
                    HSCore.components.HSDatatables.init($('#clientBeneficiariesDataTable'), {});
                }
            },
            error: function () {
                HSCore.components.HSDatatables.init($('#clientBeneficiariesDataTable'), {});
            }
        });
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
