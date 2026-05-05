let debtorForm, newDebtorModal, formResetBtn, formSubmitBtn;
let corporateSelect, debtorNotesInput;

const setup = {
    bindUI: () => {
        newDebtorModal = $('#newDebtorModal');
        debtorForm = $('#debtorForm');
        corporateSelect = $('#corporateSelect');
        debtorNotesInput = $('#debtorNotes');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
    },
    onFormSubmit: () => {
        debtorForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.saveDebtor();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        newDebtorModal.on('hidden.bs.modal', function () {
            debtorForm.removeClass('was-validated');
            debtorForm[0].reset();
            const tomSelectInstance = corporateSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
        });

        newDebtorModal.on('shown.bs.modal', function () {
            events.loadAvailableCorporates();
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },
    loadData: () => {
        events.loadTableData();
    }
};

const events = {
    loadTableData: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/debtors',
            success: function (data) {
                $('#debtorCount').text(data.length);

                const customOptions = {
                    data: data,
                    pagination: "datatablePagination",
                    info: {
                        totalQty: "#datatableWithPaginationInfoTotalQty"
                    },
                    columnDefs: [{
                        targets: [4],
                        orderable: false
                    }],
                    columns: [
                        { data: "name" },
                        {
                            data: "contactEmail",
                            render: function (data) {
                                return data || '<span class="text-muted">-</span>';
                            }
                        },
                        {
                            data: "status",
                            render: function (data) {
                                return getTranDisplayBadge(data.replaceAll('_', ' '));
                            }
                        },
                        {
                            data: "created",
                            render: function (data, type) {
                                if (type === "sort" || type === "type") return data;
                                return moment(data).format("DD MMM YYYY HH:mm");
                            }
                        },
                        {
                            data: "id",
                            render: function (data) {
                                return "<a class='btn btn-white btn-sm' href='/back-office/debtors/" +
                                    data + "'><i class='bi-eye'></i> View</a>";
                            }
                        }
                    ]
                };

                const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                HSCore.components.HSDatatables.init($('#debtorsDataTable'), dataTableOptions);
            },
            error: function (xhr) {
                HSCore.components.HSDatatables.init($('#debtorsDataTable'), {});
                const message = getSafeErrorMessage(xhr, 'Failed to load debtors');
                displayToaster('Error', message, 'error');
            }
        });
    },
    loadAvailableCorporates: () => {
        const tomSelectInstance = corporateSelect[0]?.tomselect;

        $.ajax({
            type: 'GET',
            url: '/api/back-office/debtors/corporates',
            success: function (data) {
                if (tomSelectInstance) {
                    tomSelectInstance.clearOptions();
                    data.forEach(function (corporate) {
                        tomSelectInstance.addOption({
                            value: corporate.id,
                            text: corporate.name
                        });
                    });
                    tomSelectInstance.refreshOptions(false);
                }
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to load corporates');
                displayToaster('Error', message, 'error');
            }
        });
    },
    saveDebtor: () => {
        const debtor = {
            participantId: corporateSelect.val(),
            notes: debtorNotesInput.val()
        };

        $.ajax({
            type: 'POST',
            url: '/api/back-office/debtors',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(debtor),
            beforeSend: function () {
                disableFormSubmit(true, formSubmitBtn);
                disableFormSubmit(true, formResetBtn);
            },
            success: function () {
                newDebtorModal.modal('hide');
                displayToaster('Request processed', 'Debtor registered successfully', 'success');
                events.loadTableData();
            },
            error: function (xhr) {
                newDebtorModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to register debtor');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, formSubmitBtn);
                disableFormSubmit(false, formResetBtn);
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.initializeComponents();
    setup.onFormSubmit();
    initializeCsrf();
    setup.loadData();
});
