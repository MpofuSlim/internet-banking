let corporatesDataTable;
let corporateForm, newCorporateClientModal, formResetBtn, formSubmitBtn;
let corporateNameInput, corporateEmailInput, corporateAuthTypeSelect;

const setup = {
    bindUI: () => {
        newCorporateClientModal = $('#newCorporateClientModal');
        corporateForm = $('#corporateForm');
        corporateNameInput = $('#corporateName');
        corporateEmailInput = $('#corporateEmail');
        corporateAuthTypeSelect = $('#corporateAuthType');
        corporatesDataTable = $('#corporatesDataTable');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');

    },
    onFormSubmit: () => {
        corporateForm.submit(function (event) {
                if (event.target.checkValidity()) {
                    event.preventDefault();
                    events.saveCorporate();
                }
            }
        );
    },
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: "/api/back-office/client/CORPORATE/all",
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    HSCore.components.HSDatatables.init($('#corporatesDataTable'), {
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
                        "columnDefs": [{
                            "targets": [6],
                            "orderable": false
                        }],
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
                                "data": "authType",
                            },
                            {
                                "data": "numberOfAccounts",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    let activeStatus = oData.numberOfAccounts === 0 ?
                                        '<span class="badge bg-warning rounded-pill ms-1 text-black">0</span>'
                                        : `<span class="badge bg-info rounded-pill ms-1">${oData.numberOfAccounts}</span>`;
                                    $(nTd).html(activeStatus);
                                }
                            },
                            {
                                "data": "numberOfUsers",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    let activeStatus = oData.numberOfUsers === 0 ?
                                        '<span class="badge bg-warning rounded-pill ms-1 text-black">0</span>'
                                        : `<span class="badge bg-primary rounded-pill ms-1">${oData.numberOfUsers}</span>`;
                                    $(nTd).html(activeStatus);
                                }
                            },
                            {
                                "data": "active",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    let activeStatus = oData.active === true ?
                                        '<span class="badge bg-soft-success text-success">ACTIVE</span>'
                                        : '<span class="badge bg-soft-danger text-danger">BLOCKED</span>';
                                    $(nTd).html(activeStatus);
                                }
                            },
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
                                "data": "id",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html("<a class='btn btn-white btn-sm'" +
                                        " href='/back-office/clients/corporates/" + oData.id + "'><i" +
                                        " class='bi-eye'></i> View</a>");
                                }
                            }
                        ]
                    });

                    const datatable = HSCore.components.HSDatatables.getItem(0)

                    $('#export-copy').click(function () {
                        datatable.button('.buttons-copy').trigger()
                    });

                    $('#export-excel').click(function () {
                        datatable.button('.buttons-excel').trigger()
                    });

                    $('#export-csv').click(function () {
                        datatable.button('.buttons-csv').trigger()
                    });

                    $('#export-pdf').click(function () {
                        datatable.button('.buttons-pdf').trigger()
                    });

                    $('#export-print').click(function () {
                        datatable.button('.buttons-print').trigger()
                    });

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
            error: function (response) {
                HSCore.components.HSDatatables.init($('#corporatesDataTable'), {});
            }
        });
    },
    saveCorporate: () => {
        const successNote = 'Corporate was successfully saved';
        let URL = '/api/back-office/client';
        let httpMethod = 'POST';
        const corporate = helpers.getCorporate();

        if (!isNullOrUndefined(corporate)) {
            console.log(corporate)
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(corporate),
                beforeSend: function (msg) {
                    disableFormSubmit(true, formSubmitBtn, formResetBtn);
                },
                success: function (response) {
                    newCorporateClientModal.modal('hide');
                    displayToaster('Request processed', successNote, 'success');
                    events.loadTableData();
                },
                error: function (response) {
                    newCorporateClientModal.modal('hide');
                    displayToaster('Request failed', null, 'error');
                },
                complete: function (data) {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        }
    }
}

const helpers = {
    getCorporate: () => {
        return {
            name: corporateNameInput.val(),
            email: corporateEmailInput.val(),
            authType: corporateAuthTypeSelect.val(),
            type: "CORPORATE"
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.onFormSubmit();
    setup.loadData();
});
