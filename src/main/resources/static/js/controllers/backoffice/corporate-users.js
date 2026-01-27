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
                if (event.target.checkValidity()) {
                    event.preventDefault();
                    events.addClientUser();
                }
            }
        );
    },
    loadData: () => {
        events.loadTableData();
    },
    onClickEvents: () => {
        $(document).on('click', '.initiatePasswordReset', function () {
            const itemId = $(this).attr('data-item-id');
            events.initiatePasswordReset(itemId)
        });

        $(document).on('click', '.activateUser', function () {
            const itemId = $(this).attr('data-item-id');
            events.updateUserStatus(itemId, 'ACTIVE');
        });

        $(document).on('click', '.deActivateUser', function () {
            const itemId = $(this).attr('data-item-id');
            events.updateUserStatus(itemId, 'INACTIVE');
        });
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
                                fnCreatedCell: function (nTd, sData, oData) {
                                    $(nTd).html(
                                        `
                                          <div class="hs-unfold">
                                            <button type="button" class="btn btn-ghost-secondary btn-icon btn-sm rounded-circle" id="settingsDropdown1" data-bs-toggle="dropdown" aria-expanded="false">
                                              <i class="bi-three-dots-vertical"></i>
                                            </button>

                                              <div class="dropdown-menu dropdown-menu-end mt-1"
                                                   aria-labelledby="settingsDropdown1">
                                                  <a class="dropdown-item" href="/back-office/clients/corporates/${clientId}/users/${oData.id}">
                                                      <i class="bi-eye dropdown-item-icon"></i> View
                                                  </a>
                                                  <a class="dropdown-item activateUser" 
                                                  data-item-id="${oData.id}" type="button">
                                                      <i class="bi-unlock dropdown-item-icon"></i> Activate
                                                  </a>
                                                  <a class="dropdown-item deActivateUser" 
                                                  data-item-id="${oData.id}" type="button">
                                                      <i class="bi-ban dropdown-item-icon"></i> Deactivate
                                                  </a>
                                                  <a class="dropdown-item initiatePasswordReset"
                                                     data-item-id="${oData.id}" type="button">
                                                      <i class="bi-recycle dropdown-item-icon"></i> Reset Password
                                                  </a>
                                              </div>
                                          </div>
                                        `
                                    );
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
    },
    initiatePasswordReset: (userId) => {
        const successNote = 'Password reset link sent to user by email';
        let URL = `/api/back-office/client/${clientId}/user/initiatePasswordReset`;
        let httpMethod = 'POST';
        const clientUser = {
            userId: userId
        }

        if (!isNullOrUndefined(clientUser)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(clientUser),
                success: function (response) {
                    displayToaster('Request processed', successNote, 'success');
                },
                error: function (response) {
                    console.log("Error response: " + response)
                    displayToaster('Request failed', null, 'error');
                }
            });
        } else {
            displayToaster('Adding client user failed', "Something went wrong adding client user", 'warning');
        }
    },
    updateUserStatus: (userId, status) => {
        const successNote = status === 'ACTIVE' ? 'User has been successfully activated'
            : 'User has been successfully deactivated';
        let URL = `/api/back-office/client/${clientId}/user/status`;
        let httpMethod = 'PUT';
        const request = {
            id: userId,
            status
        }

        if (!isNullOrUndefined(request)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(request),
                success: function (response) {
                    displayToaster('Request processed', successNote, 'success');
                    events.loadTableData();
                },
                error: function (response) {
                    console.log("Error response: " + response)
                    displayToaster('Request failed', null, 'error');
                }
            });
        } else {
            displayToaster('Update client user status failed', "Something went wrong updating client user status", 'warning');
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
    initializeCsrf();
    setup.onFormSubmit();
    setup.loadData();
    setup.onClickEvents();
});
