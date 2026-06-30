let clientUsersDataTable;
let addClientUserForm, addUserModal, formResetBtn, formSubmitBtn;
let firstNameInput, lastNameInput, emailInput, msisdnInput, usernameInput, userRolesSelect;

const setup = {
    bindUI: () => {
        addUserModal = $('#addUserModal');
        addClientUserForm = $('#addClientUserForm');
        firstNameInput = $('#firstName');
        lastNameInput = $('#lastName');
        emailInput = $('#email');
        msisdnInput = $('#mobileNumber');
        usernameInput = $('#username');
        userRolesSelect = $('#userRoles');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
    },
    onFormSubmit: () => {
        addClientUserForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.addSystemUser();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        addUserModal.on('hidden.bs.modal', function () {
            addClientUserForm.removeClass('was-validated');
            addClientUserForm[0].reset();
            const tomSelectInstance = userRolesSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },
    loadData: () => {
        setup.initializeDataTable();
    },
    initializeDataTable: () => {
        initServerSideDataTable(
            '#clientUsersDataTable',
            '/api/admin/user/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
        // Grab the DataTables API by selector — the init helper does not return it,
        // and ajax.reload() is needed after add/status changes.
        clientUsersDataTable = $('#clientUsersDataTable').DataTable();
    },
    onClickEvents: () => {
        $(document).on('click', '.initiatePasswordReset', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.initiatePasswordReset(itemId),
                'Reset password',
                'Send this user a password reset link? Their current password keeps working until they complete the reset.');
        });

        $(document).on('click', '.activateUser', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.updateUserStatus(itemId, 'ACTIVE'),
                'Activate user',
                'Activate this user so they can sign in again?');
        });

        $(document).on('click', '.deActivateUser', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.updateUserStatus(itemId, 'INACTIVE'),
                'Deactivate user',
                'Deactivate this user? They will be signed out and blocked from signing in until reactivated.');
        });
    }
}

const events = {
    addSystemUser: () => {
        const successNote = 'User was successfully added';
        let URL = `/api/admin/user`;
        let httpMethod = 'POST';
        const clientUser = helpers.getClientUser();

        if (!isNullOrUndefined(clientUser)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(clientUser),
                beforeSend: function (msg) {
                    disableFormSubmit(true, formSubmitBtn, formResetBtn);
                },
                success: function (response) {
                    addUserModal.modal('hide');
                    displayToaster('Request processed', successNote, 'success');
                    clientUsersDataTable.ajax.reload(null, false);
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Something went wrong adding user');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (data) {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        } else {
            displayToaster('Adding user failed', "Something went wrong adding user", 'warning');
        }
    },
    initiatePasswordReset: (userId) => {
        const successNote = 'Password reset link sent to user by email';
        let URL = `/api/admin/user/${userId}/initiatePasswordReset`;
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
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Something went wrong initiating password reset');
                    displayToaster('Request failed', message, 'error');
                }
            });
        } else {
            displayToaster('Password reset failed', "Something went wrong initiating password reset", 'warning');
        }
    },
    updateUserStatus: (userId, status) => {
        const successNote = status === 'ACTIVE' ? 'User has been successfully activated'
            : 'User has been successfully deactivated';
        let URL = `/api/admin/user/${userId}/status`;
        let httpMethod = 'PUT';
        const request = {
            userId,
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
                    clientUsersDataTable.ajax.reload(null, false);
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Something went wrong updating user status');
                    displayToaster('Request failed', message, 'error');
                }
            });
        } else {
            displayToaster('Update user status failed', "Something went wrong updating user status", 'warning');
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
            userRoles: userRolesSelect.val()
        }
    },
    tableColumns: () => [
        {
            data: 'firstName',
            fnCreatedCell: function (nTd, sData, oData) {
                $(nTd).text(`${oData.firstName} ${oData.lastName}`);
            }
        },
        {data: 'email'},
        {data: 'credential.username'},
        {
            data: 'active',
            orderable: false,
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
            data: 'credential.lastLogin',
            orderable: false,
            render: function (data) {
                return data ? moment(data).format("DD MMM YYYY HH:mm") : '—';
            }
        },
        {
            data: 'created',
            orderable: false,
            render: function (data) {
                return data ? moment(data).format("DD MMM YYYY HH:mm") : '—';
            }
        },
        {
            data: 'id',
            orderable: false,
            render: function (data) {
                return `
                  <div class="hs-unfold">
                    <button type="button" class="btn btn-ghost-secondary btn-icon btn-sm rounded-circle" data-bs-toggle="dropdown" aria-expanded="false">
                      <i class="bi-three-dots-vertical"></i>
                    </button>
                      <div class="dropdown-menu dropdown-menu-end mt-1">
                          <a class="dropdown-item" href="/admin/users/${data}">
                              <i class="bi-eye dropdown-item-icon"></i> View
                          </a>
                          <a class="dropdown-item activateUser" data-item-id="${data}" type="button">
                              <i class="bi-unlock dropdown-item-icon"></i> Activate
                          </a>
                          <a class="dropdown-item deActivateUser" data-item-id="${data}" type="button">
                              <i class="bi-ban dropdown-item-icon"></i> Deactivate
                          </a>
                          <a class="dropdown-item initiatePasswordReset" data-item-id="${data}" type="button">
                              <i class="bi-recycle dropdown-item-icon"></i> Reset Password
                          </a>
                      </div>
                  </div>
                `;
            }
        }
    ]
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.initializeComponents();
    setup.onFormSubmit();
    initializeCsrf();
    setup.loadData();
    setup.onClickEvents();
});
