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
                            {
                                data: 'created',
                                render: function (data) {
                                    return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
                                }
                            },
                            {data: 'name'},
                            {data: 'accountNumber'},
                            {
                                data: 'currency',
                                render: function (data) {
                                    return data ? data : '-';
                                }
                            },
                            {
                                data: 'type',
                                render: function (data) {
                                    return toTitleCase(data.replaceAll('_', ' '));
                                }
                            },
                            {
                                data: 'status',
                                render: function (data) {
                                    return getBeneficiaryStatusBadge(data);
                                }
                            },
                            {
                                data: 'id',
                                orderable: false,
                                render: function (data) {
                                    return '<a href="/back-office/clients/corporates/' + clientId + '/beneficiaries/' + data +
                                        '" class="btn btn-sm btn-white"><i class="bi bi-eye me-1"></i>View</a>';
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
