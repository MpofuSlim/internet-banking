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
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
    },
    onFormSubmit: () => {
        addClientUserForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.addClientUser();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        addClientUserModal.on('hidden.bs.modal', function () {
            addClientUserForm.removeClass('was-validated');
            addClientUserForm[0].reset();
            const tomSelectInstance = permissionsSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },
    initializeDataTable: () => {
        const columns = [
            {
                data: 'firstName',
                render: function (data, type, row) {
                    const name = escapeHtml(`${row.firstName} ${row.lastName}`);

                    // This list now answers "who can act at this client?", which includes people who reach it
                    // through granted profile access — their own record names a different client. Say which is
                    // which, or an operator cannot tell why someone they have never onboarded is listed here.
                    if (row.participantId && row.participantId !== clientId) {
                        return `${name} <span class="badge bg-soft-info text-info ms-1">Granted access</span>`;
                    }

                    return name;
                }
            },
            {data: 'email'},
            {data: 'credential.username'},
            {
                data: 'active',
                render: function (data, type, row) {
                    const activeStatus = row.active === true
                        ? '<span class="badge bg-soft-success text-success">ACTIVE</span>'
                        : '<span class="badge bg-soft-danger text-danger">INACTIVE</span>';

                    const lockedStatus = (row.credential && (row.credential.active === false || row.credential.locked === true))
                        ? ' <span class="badge bg-soft-danger text-danger">LOCKED</span>'
                        : ' <span class="badge bg-soft-success text-success">UNLOCKED</span>';

                    return activeStatus + lockedStatus;
                }
            },
            {
                data: 'credential.lastLogin',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
                }
            },
            {
                data: 'created',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
                }
            },
            {
                data: 'id',
                orderable: false,
                render: function (data, type, row) {
                    // A user listed here through GRANTED ACCESS has their record under their OWN client, not
                    // this one — the user detail page resolves the user within the client in its URL, so
                    // pointing at this client would 404. Send the operator where the person actually lives,
                    // which is also where their Profile Access card is.
                    const owner = row.participantId ? row.participantId : clientId;
                    return `<a class='btn btn-white btn-sm' href='/back-office/clients/corporates/${owner}/users/${data}'><i class='bi-eye'></i> View</a>`;
                }
            }
        ];

        clientUsersDataTable = initServerSideDataTable(
            '#clientUsersDataTable',
            `/api/back-office/client/${clientId}/user/paginated`,
            columns,
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
    }
}

const events = {
    addClientUser: () => {
        const successNote = 'User was successfully added';
        const URL = `/api/back-office/client/${clientId}/user`;
        const clientUser = helpers.getClientUser();

        if (!isNullOrUndefined(clientUser)) {
            $.ajax({
                type: 'POST',
                url: URL,
                contentType: 'application/json; charset=utf-8',
                data: JSON.stringify(clientUser),
                beforeSend: function () {
                    disableFormSubmit(true, formSubmitBtn, formResetBtn);
                },
                success: function () {
                    addClientUserModal.modal('hide');
                    displayToaster('Request processed', successNote, 'success');
                    if (clientUsersDataTable) {
                        clientUsersDataTable.ajax.reload(null, false);
                    }
                },
                error: function () {
                    displayToaster('Request failed', null, 'error');
                },
                complete: function () {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        } else {
            displayToaster('Adding client user failed', 'Something went wrong adding client user', 'warning');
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
    setup.initializeDataTable();
});
