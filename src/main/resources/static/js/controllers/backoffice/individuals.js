let individualsDataTable;
let individualForm, newIndividualClientModal, formResetBtn, formSubmitBtn;
let firstNameInput, lastNameInput, emailInput, msisdnInput, usernameInput, twoFactorToggle;

// Live username-availability check — the same treatment the corporate user modal got, mirroring the
// server rule (CredentialServiceImpl): 5-25 chars, starts/ends alphanumeric, dots and underscores in the
// middle. Only a username that already passes the format is worth an availability round-trip.
// Onboarding flushes the participant BEFORE the credential is validated, so a collision discovered at
// submit rolls the whole thing back — telling the operator up front is worth the round-trip.
const USERNAME_DEFAULT_ERROR = 'Please enter a valid username.';
const USERNAME_FORMAT = /^[a-zA-Z0-9][a-zA-Z0-9_.]*[a-zA-Z0-9]$/;
let usernameCheckTimer = null;
// Monotonic token so a slow response for an earlier value can never overwrite a newer one's verdict.
let usernameCheckSeq = 0;

const setup = {
    bindUI: () => {
        newIndividualClientModal = $('#newIndividualClientModal');
        individualForm = $('#individualForm');
        firstNameInput = $('#individualFirstName');
        lastNameInput = $('#individualLastName');
        emailInput = $('#individualEmail');
        msisdnInput = $('#individualMsisdn');
        usernameInput = $('#individualUsername');
        twoFactorToggle = $('#individualTwoFactor');
        individualsDataTable = $('#individualsDataTable');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
    },
    onFormSubmit: () => {
        individualForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.onboardIndividual();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        newIndividualClientModal.on('hidden.bs.modal', function () {
            individualForm.removeClass('was-validated');
            individualForm[0].reset();
            helpers.clearUsernameError();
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
    loadData: () => {
        events.loadTableData();
    }
}

const events = {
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
            url: '/api/back-office/individual/username-available',
            data: {username: username},
            success: function (response) {
                // Ignore a stale response whose value the operator has already typed past.
                if (seq !== usernameCheckSeq || usernameInput.val().trim() !== username) {
                    return;
                }
                if (response && response.available === false) {
                    showFieldError('individualUsername', 'This username is already taken. Please choose another.');
                } else {
                    helpers.clearUsernameError();
                }
            },
            // A failed availability check is advisory only — never block the operator. Onboarding still
            // enforces uniqueness server-side, so a missed check just falls back to the old behaviour.
            error: function () {
                console.debug('Username availability check failed for ' + username);
            }
        });
    },

    loadTableData: () => {
        const columns = [
            { data: "name" },
            { data: "email" },
            {
                data: "numberOfAccounts",
                render: function (data) {
                    return data === 0
                        ? '<span class="badge bg-warning rounded-pill ms-1 text-black">0</span>'
                        : '<span class="badge bg-info rounded-pill ms-1">' + data + '</span>';
                }
            },
            {
                data: "active",
                render: function (data) {
                    return data === true
                        ? '<span class="badge bg-soft-success text-success">ACTIVE</span>'
                        : '<span class="badge bg-soft-danger text-danger">BLOCKED</span>';
                }
            },
            {
                data: "created",
                render: function (data) {
                    return moment(data).format("DD MMM YYYY HH:mm");
                }
            },
            {
                data: "id",
                render: function (data) {
                    return "<a class='btn btn-white btn-sm' href='/back-office/clients/individuals/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        initServerSideDataTable(
            '#individualsDataTable',
            '/api/back-office/client/INDIVIDUAL/paginated',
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
    onboardIndividual: () => {
        const individual = helpers.getIndividual();

        if (isNullOrUndefined(individual)) {
            return;
        }

        $.ajax({
            type: 'POST',
            url: '/api/back-office/individual',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(individual),
            beforeSend: function () {
                disableFormSubmit(true, formSubmitBtn, formResetBtn);
            },
            success: function (response) {
                newIndividualClientModal.modal('hide');
                // Onboarding creates the profile, its login AND emails the credentials in one go, so
                // the whole call waits for a second officer — promising an email that has not been
                // sent would have the operator telling the customer to check an empty inbox.
                displayChangeOutcome(response,
                    'Individual onboarded. A link to set a password has been emailed to them.');
                // Reload the page, not just the table: the client count in the page header is rendered
                // server-side, so refreshing the rows alone leaves the badge contradicting them.
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to onboard the individual.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, formSubmitBtn, formResetBtn);
            }
        });
    }
}

const helpers = {
    // Reset the username field to its neutral state: drop the invalid styling and restore the default
    // helper text, so a stale "already taken" message never lingers over a fresh value.
    clearUsernameError: () => {
        usernameInput.removeClass('is-invalid');
        $('#individualUsernameError').text(USERNAME_DEFAULT_ERROR);
    },

    getIndividual: () => {
        return {
            firstName: firstNameInput.val(),
            lastName: lastNameInput.val(),
            email: emailInput.val(),
            msisdn: msisdnInput.val(),
            username: usernameInput.val(),
            // The profile-level toggle: with it off, the individual's own approval completes without a code.
            transactionConfirmationEnabled: twoFactorToggle.is(':checked')
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.onUsernameInput();
    setup.initializeComponents();
    setup.onFormSubmit();
    initializeCsrf();
    setup.loadData();
});
