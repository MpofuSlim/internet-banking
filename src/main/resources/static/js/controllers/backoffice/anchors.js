let anchorForm, newAnchorModal, formResetBtn, formSubmitBtn;
let corporateSelect, anchorNotesInput;

const setup = {
    bindUI: () => {
        newAnchorModal = $('#newAnchorModal');
        anchorForm = $('#anchorForm');
        corporateSelect = $('#corporateSelect');
        anchorNotesInput = $('#anchorNotes');
        formResetBtn = $('#formResetBtn');
        formSubmitBtn = $('#formSubmitBtn');
    },
    onFormSubmit: () => {
        anchorForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.saveAnchor();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        newAnchorModal.on('hidden.bs.modal', function () {
            anchorForm.removeClass('was-validated');
            anchorForm[0].reset();
            const tomSelectInstance = corporateSelect[0]?.tomselect;
            if (tomSelectInstance) {
                tomSelectInstance.clear();
            }
        });

        newAnchorModal.on('shown.bs.modal', function () {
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
            url: '/api/back-office/anchors',
            success: function (data) {
                $('#anchorCount').text(data.length);

                const customOptions = {
                    data: data,
                    pagination: "datatablePagination",
                    info: {
                        totalQty: "#datatableWithPaginationInfoTotalQty"
                    },
                    columnDefs: [{
                        targets: [5],
                        orderable: false
                    }],
                    columns: [
                        { data: "name" },
                        {
                            data: "registrationNumber",
                            render: function (data) {
                                return data || '<span class="text-muted">-</span>';
                            }
                        },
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
                                return "<a class='btn btn-white btn-sm' href='/back-office/anchors/" +
                                    data + "'><i class='bi-eye'></i> View</a>";
                            }
                        }
                    ]
                };

                const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                HSCore.components.HSDatatables.init($('#anchorsDataTable'), dataTableOptions);
            },
            error: function (xhr) {
                HSCore.components.HSDatatables.init($('#anchorsDataTable'), {});
                const message = getSafeErrorMessage(xhr, 'Failed to load anchors');
                displayToaster('Error', message, 'error');
            }
        });
    },
    loadAvailableCorporates: () => {
        const tomSelectInstance = corporateSelect[0]?.tomselect;

        $.ajax({
            type: 'GET',
            url: '/api/back-office/anchors/corporates',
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
    saveAnchor: () => {
        const anchor = {
            participantId: corporateSelect.val(),
            notes: anchorNotesInput.val()
        };

        $.ajax({
            type: 'POST',
            url: '/api/back-office/anchors',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(anchor),
            beforeSend: function () {
                disableFormSubmit(true, formSubmitBtn, formResetBtn);
            },
            success: function () {
                newAnchorModal.modal('hide');
                displayToaster('Request processed', 'Anchor registered successfully', 'success');
                events.loadTableData();
            },
            error: function (xhr) {
                newAnchorModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to register anchor');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, formSubmitBtn, formResetBtn);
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
