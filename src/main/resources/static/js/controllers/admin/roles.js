let rolesDataTable, roleModal, roleForm;
let roleNameInput, roleDescriptionInput, roleFormSubmitBtn, roleFormResetBtn;
let permissionCatalog = [];
let roles = [];
let editingRoleId = null;

const setup = {
    bindUI: () => {
        rolesDataTable = $('#rolesDataTable');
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
        events.loadTableData();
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

        $(document).on('click', '.editRole', function () {
            events.openEditModal($(this).attr('data-item-id'));
        });

        $(document).on('click', '.deleteRole', function () {
            const roleId = $(this).attr('data-item-id');
            const role = helpers.findRole(roleId);
            confirmationPrompt(
                () => events.deleteRole(roleId),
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
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/admin/role/all`,
            success: function (response) {
                roles = isNullOrUndefined(response) ? [] : response;
                helpers.renderTable();
            },
            error: function (xhr) {
                roles = [];
                helpers.renderTable();
                const message = getSafeErrorMessage(xhr, 'Failed to load roles');
                displayToaster('Request failed', message, 'error');
            }
        });
    },
    openEditModal: (roleId) => {
        const role = helpers.findRole(roleId);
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
                events.loadTableData();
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
                events.loadTableData();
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
    findRole: (roleId) => roles.find(role => role.id === roleId),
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
    renderTable: () => {
        HSCore.components.HSDatatables.init(rolesDataTable, {
            "order": [],
            "isResponsive": false,
            "isShowPaging": false,
            "pageLength": 10,
            "search": "#datatableSearch",
            "entries": "#datatableEntries",
            "pagination": "datatablePagination",
            "columnDefs": [{
                "targets": [6],
                "orderable": false
            }],
            "info": {
                "totalQty": "#datatableWithPaginationInfoTotalQty"
            },
            language: {
                zeroRecords: `<div class="text-center p-4">
              <img class="mb-3" src="/svg/illustrations/oc-error.svg" alt="Image Description" style="width: 10rem;" data-hs-theme-appearance="default">
              <img class="mb-3" src="/svg/illustrations-light/oc-error.svg" alt="Image Description" style="width: 10rem;" data-hs-theme-appearance="dark">
            <p class="mb-0">No data to show</p>
            </div>`
            },
            destroy: true,
            data: roles,
            columns: [
                {
                    "data": "name",
                    fnCreatedCell: function (nTd, sData) {
                        $(nTd).text(sData);
                    }
                },
                {
                    "data": "description",
                    fnCreatedCell: function (nTd, sData) {
                        $(nTd).text(sData || '');
                    }
                },
                {
                    "data": "permissions",
                    render: function (data) {
                        const count = isNullOrUndefined(data) ? 0 : data.length;
                        return `<span class="badge bg-soft-dark text-dark">${count}</span>`;
                    }
                },
                {
                    "data": "systemRole",
                    render: function (data) {
                        return data === true
                            ? '<span class="badge bg-soft-info text-info">SYSTEM</span>'
                            : '<span class="badge bg-soft-secondary text-secondary">CUSTOM</span>';
                    }
                },
                {
                    "data": "userCount",
                    render: function (data) {
                        if (!data) {
                            return '<span class="text-muted">none</span>';
                        }
                        return `<span class="badge bg-soft-primary text-primary">${data}</span>`;
                    }
                },
                {
                    "data": "created",
                    render: function (data, type) {
                        if (type === "sort" || type === "type") {
                            return data;
                        }
                        return moment(data).format("DD MMM YYYY HH:mm");
                    }
                },
                {
                    "data": "id",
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
        });
    }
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
