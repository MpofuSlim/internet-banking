let corporatesDataTable;
let corporatesDataTableInstance;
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
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.saveCorporate();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        newCorporateClientModal.on('hidden.bs.modal', function () {
            corporateForm.removeClass('was-validated');
            corporateForm[0].reset();
            // Reset TomSelect if initialized
            const tomSelectInstance = corporateAuthTypeSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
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
            { data: "authType" },
            {
                data: "numberOfAccounts",
                render: function (data) {
                    return data === 0
                        ? '<span class="badge bg-warning rounded-pill ms-1 text-black">0</span>'
                        : '<span class="badge bg-info rounded-pill ms-1">' + data + '</span>';
                }
            },
            {
                data: "numberOfUsers",
                render: function (data) {
                    return data === 0
                        ? '<span class="badge bg-warning rounded-pill ms-1 text-black">0</span>'
                        : '<span class="badge bg-primary rounded-pill ms-1">' + data + '</span>';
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
                    return "<a class='btn btn-white btn-sm' href='/back-office/clients/corporates/" + data + "'><i class='bi-eye'></i> View</a>";
                }
            }
        ];

        corporatesDataTableInstance = initServerSideDataTable(
            '#corporatesDataTable',
            '/api/back-office/client/CORPORATE/paginated',
            columns,
            {
                ordering: false,
                pagination: "datatablePagination",
                info: {
                    totalQty: "#datatableWithPaginationInfoTotalQty"
                }
            }
        );

        $('.js-datatable-filter').on('change', function () {
            var $this = $(this),
                elVal = $this.val(),
                targetColumnIndex = $this.data('target-column-index');

            if (elVal === 'null') elVal = '';

            const datatable = HSCore.components.HSDatatables.getItem(0);
            datatable.column(targetColumnIndex).search(elVal).draw();
        });
    },
    reloadTableData: () => {
        if (corporatesDataTableInstance) {
            corporatesDataTableInstance.ajax.reload(null, false);
        }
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
                    events.reloadTableData();
                },
                error: function (xhr) {
                    // Keep the modal open so the operator can fix the input, and tell them WHY it failed
                    // (e.g. a duplicate/validation reason) instead of a reason-less "Request failed".
                    const message = getSafeErrorMessage(xhr, 'Something went wrong saving the corporate. Please try again.');
                    displayToaster('Request failed', message, 'error');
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
    setup.modalEvents();
    setup.initializeComponents();
    setup.onFormSubmit();
    initializeCsrf();
    setup.loadData();
});
