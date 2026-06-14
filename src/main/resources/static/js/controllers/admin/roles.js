let rolesDataTable, roleModal, roleForm;
let roleNameInput, roleDescriptionInput, roleFormSubmitBtn, roleFormResetBtn;
let permissionCatalog = [];
let editingRoleId = null;

const setup = {
    bindUI: () => {
        roleModal = $('#roleModal');
        roleForm = $('#roleForm');
        roleNameInput = $('#roleName');
        roleDescriptionInput = $('#roleDescription');
        roleFormSubmitBtn = $('#roleFormSubmitBtn');
        roleFormResetBtn = $('#roleFormResetBtn');
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },
    loadData: () => {
        events.loadPermissionCatalog();
        setup.initializeDataTable();
    },
    initializeDataTable: () => {
        initServerSideDataTable(
            '#rolesDataTable',
            '/api/admin/role/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
        // Grab the DataTables API by selector — the init helper does not return it,
        // and row()/ajax.reload() are needed by the edit/delete handlers.
        rolesDataTable = $('#rolesDataTable').DataTable();
    },
    onFormSubmit: () => {
        roleForm.submit(function (event) {
            event.preventDefault();

            const noPermissionSelected = helpers.getCheckedPermissions().length === 0;
            toggleElementVisibility('permissionMatrixError', noPermissionSelected);

            if (event.target.checkValidity() && !noPermissionSelected) {
                events.saveRole();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        roleModal.on('hidden.bs.modal', function () {
            roleForm.removeClass('was-validated');
            roleForm[0].reset();
            editingRoleId = null;
            roleNameInput.prop('readonly', false);
            toggleElementVisibility('roleNameLockedHint');
            toggleElementVisibility('permissionMatrixError');
            $('#permissionMatrix input[type=checkbox]').prop('checked', false);
        });
    },
    onClickEvents: () => {
        $('#addRoleBtn').on('click', function () {
            $('#roleModalLabel').text('Add Role');
            roleModal.modal('show');
        });

        // Server-side: the full role object lives in the DataTable's row data, so
        // there is no need to re-fetch or cache the whole list.
        $('#rolesDataTable').on('click', '.editRole', function () {
            events.openEditModal(rolesDataTable.row($(this).closest('tr')).data());
        });

        $('#rolesDataTable').on('click', '.deleteRole', function () {
            const role = rolesDataTable.row($(this).closest('tr')).data();
            confirmationPrompt(
                () => events.deleteRole(role.id),
                'Delete role',
                `Delete the role "${role ? role.name : ''}"? Users must be unassigned first.`);
        });
    }
}

const events = {
    loadPermissionCatalog: () => {
        $.ajax({
            type: "GET",
            url: `/api/admin/permission/all`,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    permissionCatalog = response;
                    helpers.renderPermissionMatrix();
                }
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to load permissions');
                displayToaster('Request failed', message, 'error');
            }
        });
    },
    openEditModal: (role) => {
        if (isNullOrUndefined(role)) {
            return;
        }

        editingRoleId = role.id;
        $('#roleModalLabel').text('Edit Role');
        roleNameInput.val(role.name);
        roleDescriptionInput.val(role.description);

        // seeded role names are referenced by support procedures — locked server-side too
        roleNameInput.prop('readonly', role.systemRole === true);
        toggleElementVisibility('roleNameLockedHint', role.systemRole === true);

        $('#permissionMatrix input[type=checkbox]').each(function () {
            $(this).prop('checked', role.permissions.includes($(this).val()));
        });

        roleModal.modal('show');
    },
    saveRole: () => {
        const isEdit = !isNullOrUndefined(editingRoleId);
        const URL = isEdit ? `/api/admin/role/${editingRoleId}` : `/api/admin/role`;
        const httpMethod = isEdit ? 'PUT' : 'POST';
        const successNote = isEdit ? 'Role was updated' : 'Role was created';

        const role = {
            name: roleNameInput.val(),
            description: roleDescriptionInput.val(),
            permissions: helpers.getCheckedPermissions()
        };

        $.ajax({
            type: httpMethod,
            url: URL,
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(role),
            beforeSend: function () {
                disableFormSubmit(true, roleFormSubmitBtn, roleFormResetBtn);
            },
            success: function () {
                roleModal.modal('hide');
                displayToaster('Request processed', successNote, 'success');
                rolesDataTable.ajax.reload(null, false);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong saving the role');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, roleFormSubmitBtn, roleFormResetBtn);
            }
        });
    },
    deleteRole: (roleId) => {
        $.ajax({
            type: 'DELETE',
            url: `/api/admin/role/${roleId}`,
            success: function () {
                displayToaster('Request processed', 'Role was deleted', 'success');
                rolesDataTable.ajax.reload(null, false);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong deleting the role');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
}

const helpers = {
    canManageRoles: () => document.getElementById('canManageRoles') !== null,
    getCheckedPermissions: () => $('#permissionMatrix input[type=checkbox]:checked')
        .map(function () { return $(this).val(); }).get(),
    renderPermissionMatrix: () => {
        const groups = {};
        permissionCatalog.forEach(permission => {
            (groups[permission.domain] = groups[permission.domain] || []).push(permission);
        });

        let html = '';
        Object.keys(groups).forEach(domain => {
            html += `<div class="col-sm-6 mb-3">
                <h6 class="text-cap mb-2">${escapeHtml(domain)}</h6>`;
            groups[domain].forEach(permission => {
                html += `<div class="form-check">
                    <input class="form-check-input" type="checkbox" value="${escapeHtml(permission.name)}"
                           id="perm-${escapeHtml(permission.name)}">
                    <label class="form-check-label" for="perm-${escapeHtml(permission.name)}"
                           title="${escapeHtml(permission.description)}">
                        ${escapeHtml(permission.description)}
                    </label>
                </div>`;
            });
            html += `</div>`;
        });
        $('#permissionMatrix').html(html);
    },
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
            data: 'permissions',
            orderable: false,
            render: function (data) {
                const count = isNullOrUndefined(data) ? 0 : data.length;
                return `<span class="badge bg-soft-dark text-dark">${count}</span>`;
            }
        },
        {
            data: 'systemRole',
            orderable: false,
            render: function (data) {
                return data === true
                    ? '<span class="badge bg-soft-info text-info">SYSTEM</span>'
                    : '<span class="badge bg-soft-secondary text-secondary">CUSTOM</span>';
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
                // read-only viewers get no action buttons at all — clicking
                // Edit only to be denied on save confuses non-technical staff
                if (!helpers.canManageRoles()) {
                    return '<span class="text-muted small">View only</span>';
                }
                let actions = `<button type="button" class="btn btn-sm btn-soft-primary editRole me-1"
                        data-item-id="${data}"><i class="bi-pencil"></i> Edit</button>`;
                if (row.systemRole !== true) {
                    actions += `<button type="button" class="btn btn-sm btn-soft-danger deleteRole"
                        data-item-id="${data}"><i class="bi-trash"></i> Delete</button>`;
                }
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
