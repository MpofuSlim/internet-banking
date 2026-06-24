let departmentsDataTable, departmentModal, departmentForm;
let departmentNameInput, departmentDescriptionInput, departmentActiveInput;
let departmentFormSubmitBtn, departmentFormResetBtn;
let editingDepartmentId = null;

const setup = {
    bindUI: () => {
        departmentModal = $('#departmentModal');
        departmentForm = $('#departmentForm');
        departmentNameInput = $('#departmentName');
        departmentDescriptionInput = $('#departmentDescription');
        departmentActiveInput = $('#departmentActive');
        departmentFormSubmitBtn = $('#departmentFormSubmitBtn');
        departmentFormResetBtn = $('#departmentFormResetBtn');
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },
    loadData: () => {
        setup.initializeDataTable();
    },
    initializeDataTable: () => {
        initServerSideDataTable(
            '#departmentsDataTable',
            '/api/admin/department/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
        // The init helper does not return the API; grab it by selector for row()/ajax.reload().
        departmentsDataTable = $('#departmentsDataTable').DataTable();
    },
    onFormSubmit: () => {
        departmentForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.saveDepartment();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        departmentModal.on('hidden.bs.modal', function () {
            departmentForm.removeClass('was-validated');
            departmentForm[0].reset();
            editingDepartmentId = null;
            departmentActiveInput.prop('checked', true);
        });
    },
    onClickEvents: () => {
        $('#addDepartmentBtn').on('click', function () {
            $('#departmentModalLabel').text('Add Department');
            departmentModal.modal('show');
        });

        // Server-side: the full department object lives in the DataTable's row data.
        $('#departmentsDataTable').on('click', '.editDepartment', function () {
            events.openEditModal(departmentsDataTable.row($(this).closest('tr')).data());
        });

        $('#departmentsDataTable').on('click', '.deleteDepartment', function () {
            const department = departmentsDataTable.row($(this).closest('tr')).data();
            confirmationPrompt(
                () => events.deleteDepartment(department.id),
                'Delete department',
                `Delete the department "${department ? department.name : ''}"? Users must be unassigned first.`);
        });
    }
}

const events = {
    openEditModal: (department) => {
        if (isNullOrUndefined(department)) {
            return;
        }

        editingDepartmentId = department.id;
        $('#departmentModalLabel').text('Edit Department');
        departmentNameInput.val(department.name);
        departmentDescriptionInput.val(department.description);
        departmentActiveInput.prop('checked', department.active === true);

        departmentModal.modal('show');
    },
    saveDepartment: () => {
        const isEdit = !isNullOrUndefined(editingDepartmentId);
        const URL = isEdit ? `/api/admin/department/${editingDepartmentId}` : `/api/admin/department`;
        const httpMethod = isEdit ? 'PUT' : 'POST';
        const successNote = isEdit ? 'Department was updated' : 'Department was created';

        const department = {
            name: departmentNameInput.val(),
            description: departmentDescriptionInput.val(),
            active: departmentActiveInput.is(':checked')
        };

        $.ajax({
            type: httpMethod,
            url: URL,
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(department),
            beforeSend: function () {
                disableFormSubmit(true, departmentFormSubmitBtn, departmentFormResetBtn);
            },
            success: function () {
                departmentModal.modal('hide');
                displayToaster('Request processed', successNote, 'success');
                departmentsDataTable.ajax.reload(null, false);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong saving the department');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, departmentFormSubmitBtn, departmentFormResetBtn);
            }
        });
    },
    deleteDepartment: (departmentId) => {
        $.ajax({
            type: 'DELETE',
            url: `/api/admin/department/${departmentId}`,
            success: function () {
                displayToaster('Request processed', 'Department was deleted', 'success');
                departmentsDataTable.ajax.reload(null, false);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong deleting the department');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
}

const helpers = {
    canManageDepartments: () => document.getElementById('canManageDepartments') !== null,
    tableColumns: () => [
        {
            data: 'name',
            fnCreatedCell: function (nTd, sData) {
                $(nTd).text(sData);
            }
        },
        {
            data: 'description',
            fnCreatedCell: function (nTd, sData) {
                $(nTd).text(sData || '');
            }
        },
        {
            data: 'active',
            orderable: false,
            render: function (data) {
                return data === true
                    ? '<span class="badge bg-soft-success text-success">ACTIVE</span>'
                    : '<span class="badge bg-soft-secondary text-secondary">INACTIVE</span>';
            }
        },
        {
            data: 'userCount',
            orderable: false,
            render: function (data) {
                if (!data) {
                    return '<span class="text-muted">none</span>';
                }
                return `<span class="badge bg-soft-primary text-primary">${data}</span>`;
            }
        },
        {
            data: 'created',
            orderable: false,
            render: function (data) {
                return moment(data).format("DD MMM YYYY HH:mm");
            }
        },
        {
            data: 'id',
            orderable: false,
            render: function (data, type, row) {
                // read-only viewers get no action buttons — an Edit that only fails on save confuses staff
                if (!helpers.canManageDepartments()) {
                    return '<span class="text-muted small">View only</span>';
                }
                let actions = `<button type="button" class="btn btn-sm btn-soft-primary editDepartment me-1"
                        data-item-id="${data}"><i class="bi-pencil"></i> Edit</button>`;
                actions += `<button type="button" class="btn btn-sm btn-soft-danger deleteDepartment"
                        data-item-id="${data}"><i class="bi-trash"></i> Delete</button>`;
                return actions;
            }
        }
    ]
}

$(document).ready(function () {
    initializeCsrf();
    setup.bindUI();
    setup.initializeComponents();
    setup.onFormSubmit();
    setup.modalEvents();
    setup.onClickEvents();
    setup.loadData();
});
