let clientUsersDataTable;
let addClientUserForm, addClientUserModal, formResetBtn, formSubmitBtn;
let firstNameInput, lastNameInput, emailInput, msisdnInput, usernameInput, permissionsSelect;

const setup = {
    bindUI: () => {
        addClientUserModal = $('#addClientUserModal');
        addClientUserForm = $('#addClientUserForm');
        firstNameInput = $('#firstName');
        lastNameInput = $('#lastName');
        emailInput = $('#email');
        msisdnInput = $('#mobileNumber');
        usernameInput = $('#username');
        permissionsSelect = $('#permissions');
        clientUsersDataTable = $('#clientUsersDataTable');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');

    },
    onFormSubmit: () => {
        addClientUserForm.submit(function (event) {
            event.preventDefault();  // Always prevent form submission

            if (event.target.checkValidity()) {
                events.addClientUser();
            } else {
                // Show validation errors using Bootstrap's validation styles
                $(this).addClass('was-validated');
            }
        });
    },
    loadData: () => {
        events.loadTableData();
    },
    modalEvents: () => {
        addClientUserModal.on('hidden.bs.modal', function () {
            addClientUserForm.removeClass('was-validated');
            addClientUserForm[0].reset();
            // Reset TomSelect if initialized
            const tomSelectInstance = permissionsSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
        });
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/back-office/client/${clientId}/user/all`,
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
                        "columnDefs": [{
                            "targets": [5],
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
                                "data": "firstName",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(`${oData.firstName} ${oData.lastName}`);
                                }
                            },
                            {
                                "data": "email",
                            },
                            {
                                "data": "credential.username",
                            },
                            {
                                "data": "active",
                                fnCreatedCell: function (nTd, sData, oData) {
                                    let activeStatus = oData.active === true ?
                                        '<span class="badge bg-soft-success text-success">ACTIVE</span>'
                                        : '<span class="badge bg-soft-danger text-danger">INACTIVE</span>';

                                    let lockedStatus = (oData.credential.active === false
                                        || oData.credential.locked === true) ?
                                        ' <span class="badge bg-soft-danger text-danger">LOCKED</span>'
                                        : ' <span class="badge bg-soft-success text-success">UNLOCKED</span>';

                                    $(nTd).html(activeStatus + lockedStatus);
                                }
                            },
                            {
                                "data": "credential.lastLogin",
                                render: function (data, type, row) {
                                    if (type === "sort" || type === "type") {
                                        return data;
                                    }
                                    return moment(data).format("DD MMM YYYY HH:mm");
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
                                render: function (data, type, row) {
                                    return `<a class='btn btn-white btn-sm' href='/back-office/clients/corporates/${clientId}/users/${data}'><i class='bi-eye'></i> View</a>`;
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
    },
    addClientUser: () => {
        const successNote = 'User was successfully added';
        let URL = `/api/back-office/client/${clientId}/user`;
        let httpMethod = 'POST';
        const clientUser = helpers.getClientUser();

        if (!isNullOrUndefined(clientUser)) {
            console.log(clientUser)
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(clientUser),
                beforeSend: function (msg) {
                    disableFormSubmit(true, formSubmitBtn, formResetBtn);
                },
                success: function (response) {
                    addClientUserModal.modal('hide');
                    displayToaster('Request processed', successNote, 'success');
                    events.loadTableData();
                },
                error: function (response) {
                    console.log("Error response: " + response)
                    displayToaster('Request failed', null, 'error');
                },
                complete: function (data) {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        } else {
            displayToaster('Adding client user failed', "Something went wrong adding client user", 'warning');
        }
    }
}

const helpers = {
    getClientUser: () => {
        return {
            firstName: firstNameInput.val(),
            lastName: lastNameInput.val(),
            email: emailInput.val(),
            msisdn: msisdnInput.val(),
            credential: {
                username: usernameInput.val()
            },
            participantId: clientId,
            userPermissions: permissionsSelect.val()
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.initializeComponents();
    setup.onFormSubmit();
    initializeCsrf();
    setup.loadData();
});
