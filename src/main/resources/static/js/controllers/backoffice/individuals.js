let individualsDataTable;
let individualsDataTableInstance;
let individualForm, newIndividualClientModal, formResetBtn, formSubmitBtn;
let firstNameInput, lastNameInput, emailInput, msisdnInput, usernameInput, twoFactorToggle;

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

        individualsDataTableInstance = initServerSideDataTable(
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
    reloadTableData: () => {
        if (individualsDataTableInstance) {
            individualsDataTableInstance.ajax.reload(null, false);
        }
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
            success: function () {
                newIndividualClientModal.modal('hide');
                displayToaster('Request processed',
                    'Individual onboarded. A link to set a password has been emailed to them.', 'success');
                events.reloadTableData();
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
    setup.initializeComponents();
    setup.onFormSubmit();
    initializeCsrf();
    setup.loadData();
});
