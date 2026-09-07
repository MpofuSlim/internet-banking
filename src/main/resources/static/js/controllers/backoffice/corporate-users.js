let clientUsersDataTable;
let addClientUserForm, addClientUserModal, formResetBtn, formSubmitBtn;
let firstNameInput, lastNameInput, emailInput, msisdnInput, usernameInput, permissionsSelect;

// Live username-availability check ---------------------------------------------------------------
// Mirrors the server rule (CredentialServiceImpl): 5-25 chars, starts/ends alphanumeric, dots and
// underscores allowed in the middle. Only usernames that already pass this are worth an availability
// round-trip. The default feedback text is restored whenever the field is cleared of a server reason.
const USERNAME_DEFAULT_ERROR = 'Please enter a valid username.';
const USERNAME_FORMAT = /^[a-zA-Z0-9][a-zA-Z0-9_.]*[a-zA-Z0-9]$/;
let usernameCheckTimer = null;
// Monotonic token so a slow response for an earlier value can never overwrite a newer one's verdict.
let usernameCheckSeq = 0;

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
            helpers.clearUsernameError();
            const tomSelectInstance = permissionsSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
        });
    },
    onUsernameInput: () => {
        // Any keystroke invalidates a prior "taken" verdict, so clear it immediately, then re-check once
        // typing settles. Checking on blur too catches a paste-and-tab that never fires the debounce.
        usernameInput.on('input', function () {
            helpers.clearUsernameError();
            clearTimeout(usernameCheckTimer);
            usernameCheckTimer = setTimeout(events.checkUsernameAvailability, 500);
        });
        usernameInput.on('blur', function () {
            clearTimeout(usernameCheckTimer);
            events.checkUsernameAvailability();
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
        // The capture endpoint, not the old direct create: a new user's login details are emailed
        // when a second officer approves, and never at this call.
        const URL = `/api/back-office/onboarding/client/${clientId}/user`;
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
                success: function (response) {
                    addClientUserModal.modal('hide');
                    displayChangeOutcome(response, successNote);
                    if (clientUsersDataTable) {
                        clientUsersDataTable.ajax.reload(null, false);
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Something went wrong adding the user. Please try again.');

                    // The commonest create failure is a duplicate username — the live check catches most, but a
                    // race (or a check skipped) still surfaces the server's plain-text reject. Pin it to the field
                    // so the operator sees WHICH input to fix, not just a generic "Request failed" toast.
                    if (xhr.status === 400 && message.toLowerCase().includes('username already exists')) {
                        showFieldError('username', 'This username is already taken. Please choose another.');
                        displayToaster('Username taken', 'That username is already in use. Please choose a different one.', 'error');
                        usernameInput.trigger('focus');
                        return;
                    }

                    displayToaster('Request failed', message, 'error');
                },
                complete: function () {
                    disableFormSubmit(false, formSubmitBtn, formResetBtn);
                }
            });
        } else {
            displayToaster('Adding client user failed', 'Something went wrong adding client user', 'warning');
        }
    },

    checkUsernameAvailability: () => {
        const username = usernameInput.val().trim();

        // Nothing to check until the value is a well-formed username — a half-typed one isn't "taken",
        // it's just incomplete, and the browser's own format validation already covers that on submit.
        if (!USERNAME_FORMAT.test(username) || username.length < 5 || username.length > 25) {
            return;
        }

        const seq = ++usernameCheckSeq;

        $.ajax({
            type: 'GET',
            url: `/api/back-office/client/${clientId}/user/username-available`,
            data: {username: username},
            success: function (response) {
                // Ignore a stale response whose value the operator has already typed past.
                if (seq !== usernameCheckSeq || usernameInput.val().trim() !== username) {
                    return;
                }
                if (response && response.available === false) {
                    showFieldError('username', 'This username is already taken. Please choose another.');
                } else {
                    helpers.clearUsernameError();
                }
            },
            // A failed availability check is advisory only — never block the operator. The create call
            // still enforces uniqueness server-side, so a missed check just falls back to the old behaviour.
            error: function () {
                console.debug('Username availability check failed for ' + username);
            }
        });
    }
}

const helpers = {
    // Reset the username field to its neutral state: drop the invalid styling and restore the default
    // helper text, so a stale "already taken" message never lingers over a fresh value.
    clearUsernameError: () => {
        usernameInput.removeClass('is-invalid');
        $('#usernameError').text(USERNAME_DEFAULT_ERROR);
    },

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
    setup.onUsernameInput();
    initializeCsrf();
    setup.initializeDataTable();
});
