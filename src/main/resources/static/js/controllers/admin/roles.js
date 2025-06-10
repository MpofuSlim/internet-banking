const setup = {
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/admin/role/all`,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    HSCore.components.HSDatatables.init($('#clientUsersDataTable'), {
                        dom: 'Bfrtip',
                        buttons: [
                            {
                                extend: 'copy',
                                className: 'd-none'
                            },
                            {
                                extend: 'excel',
                                className: 'd-none'
                            },
                            {
                                extend: 'csv',
                                className: 'd-none'
                            },
                            {
                                extend: 'pdf',
                                className: 'd-none'
                            },
                            {
                                extend: 'print',
                                className: 'd-none'
                            },
                        ],
                        "order": [],
                        "isResponsive": false,
                        "isShowPaging": false,
                        "pageLength": 10,
                        "search": "#datatableSearch",
                        "entries": "#datatableEntries",
                        "pagination": "datatablePagination",
                        "info": {
                            "totalQty": "#datatableWithPaginationInfoTotalQty"
                        },
                        language: {
                            zeroRecords: `<div class="text-center p-4">
              <img class="mb-3" src="/svg/illustrations/oc-error.svg" alt="Image Description" style="width: 10rem;" data-hs-theme-appearance="default">
              <img class="mb-3" src="/svg/illustrations-light/oc-error.svg" alt="Image Description" style="width: 10rem;" data-hs-theme-appearance="dark">
            <p class="mb-0">No data to show</p>
            </div>`
                        },
                        destroy: true,
                        data: response,
                        columns: [
                            {
                                "data": "name",
                            },
                            {
                                "data": "description",
                            },
                            {
                                "data": "created",
                                render: function (data, type, row) {
                                    if (type === "sort" || type === "type") {
                                        return data;
                                    }
                                    return moment(data).format("DD MMM YYYY HH:mm");
                                }
                            }
                        ]
                    });

                    const datatable = HSCore.components.HSDatatables.getItem(0)

                    $('#export-excel').click(function () {
                        datatable.button('.buttons-excel').trigger()
                    });

                    $('#export-csv').click(function () {
                        datatable.button('.buttons-csv').trigger()
                    });

                    $('#export-pdf').click(function () {
                        datatable.button('.buttons-pdf').trigger()
                    });

                    $('.js-datatable-filter').on('change', function () {
                        var $this = $(this),
                            elVal = $this.val(),
                            targetColumnIndex = $this.data('target-column-index');

                        if (elVal === 'null') elVal = ''

                        datatable.column(targetColumnIndex).search(elVal).draw();
                    });
                } else {
                    HSCore.components.HSDatatables.init($('#clientUsersDataTable'), {});
                }
            },
            error: function () {
                HSCore.components.HSDatatables.init($('#clientUsersDataTable'), {});
            }
        });
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
