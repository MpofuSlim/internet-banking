/**
 * Admin System Settings Controller
 */
const addSettingForm = $('#addSettingForm');
const editSettingForm = $('#editSettingForm');
const addSettingModal = $('#addSettingModal');
const editSettingModal = $('#editSettingModal');
const addSettingCancelBtn = $('#addSettingModal .modal-footer [data-bs-dismiss="modal"]');
const editSettingCancelBtn = $('#editSettingModal .modal-footer [data-bs-dismiss="modal"]');

let settingsTable = null;

$(document).ready(function() {
    initializeCsrf();
    events.initializeComponents();
    events.initDataTable();
    events.onFormSubmit();
    events.modalEvents();
    events.bindEvents();
});

/**
 * Show a rejected save at the Value field as well as in the toast. A refusal names the key
 * and what is wrong with the value; the toast auto-dismisses, so on its own it leaves the
 * admin staring at a form with no indication of which field the server objected to.
 */
function showValueFieldError(form, textareaSelector, message) {
    const field = $(textareaSelector)[0];
    if (!field) return;
    $(textareaSelector).siblings('.invalid-feedback').text(message);
    field.setCustomValidity(message);
    form.addClass('was-validated');
    // Put the caret where the correction has to be made — a keyboard or screen-reader user
    // otherwise has to hunt the modal for whatever the announcement referred to.
    field.focus();
}

const events = {
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },

    initDataTable: () => {
        settingsTable = $('#systemSettingsTable').DataTable({
            processing: true,
            serverSide: true,
            ajax: {
                url: '/api/admin/system-settings/search',
                type: 'GET',
                error: function (xhr) {
                    $('#systemSettingsTable_processing').css('display', 'none');
                    const message = getSafeErrorMessage(xhr, 'Unable to load the settings list right now, please try again later.');
                    if (xhr.status !== 401) {
                        displayToaster('Request failed', message, 'error');
                    }
                },
                data: function(d) {
                    const params = {
                        draw: d.draw,
                        start: d.start,
                        length: d.length
                    };

                    const search = $('#keyFilter').val();
                    if (search && search.trim()) {
                        params.search = search.trim();
                    }

                    return params;
                }
            },
            columns: [
                {
                    data: "key",
                    render: function(data) {
                        return '<code>' + escapeHtml(data) + '</code>';
                    }
                },
                {
                    data: "description",
                    render: function(data) {
                        return escapeHtml(data || '-');
                    }
                },
                {
                    data: "jsonValue",
                    render: function(data) {
                        return data
                            ? '<span class="badge bg-soft-info text-info">JSON</span>'
                            : '<span class="badge bg-soft-secondary text-secondary">Text</span>';
                    }
                },
                {
                    data: "value",
                    render: function(data) {
                        return '<small class="text-muted">' + events.getValuePreview(data) + '</small>';
                    }
                },
                {
                    data: "enabled",
                    render: function(data) {
                        return data
                            ? '<span class="badge bg-soft-success text-success">Active</span>'
                            : '<span class="badge bg-soft-secondary text-secondary">Inactive</span>';
                    }
                },
                {
                    data: "key",
                    render: function(data) {
                        // read-only viewers get no action button — an Edit that only fails on save
                        // with "Access denied" wastes the viewer's time and reads as a fault
                        if (!events.canManageSettings()) {
                            return '<span class="text-muted small">View only</span>';
                        }
                        return '<button class="btn btn-sm btn-white edit-setting-btn" data-key="' + escapeHtml(data) + '"' +
                            ' aria-label="Edit ' + escapeHtml(data) + '">' +
                            '<i class="bi-pencil"></i> Edit</button>';
                    }
                }
            ],
            pageLength: 10,
            ordering: false,
            searching: false,
            language: {
                zeroRecords: '<div class="text-center p-4">' +
                    '<img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">' +
                    '<img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">' +
                    '<p class="mb-0">No settings match that key</p></div>',
                emptyTable: '<div class="text-center p-4">' +
                    '<img class="mb-3" src="/svg/illustrations/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="default">' +
                    '<img class="mb-3" src="/svg/illustrations-light/oc-browse.svg" alt="" style="width: 10rem;" data-hs-theme-appearance="dark">' +
                    '<p class="mb-0">No settings yet. Add one to override a configured default.</p></div>',
                processing: '<div class="spinner-border text-primary" role="status"><span class="visually-hidden">Loading...</span></div>'
            },
            drawCallback: function(settings) {
                applyMobileCardLabels('#systemSettingsTable');
                var info = this.api().page.info();
                $('#datatableWithPaginationInfoTotalQty').text(info.recordsTotal);
            }
        });
    },

    canManageSettings: () => document.getElementById('canManageSystemSettings') !== null,

    getValuePreview: (value) => {
        if (!value) return '-';
        if (value.length > 50) {
            return escapeHtml(value.substring(0, 50)) + '...';
        }
        return escapeHtml(value);
    },

    onFormSubmit: () => {
        addSettingForm.on('submit', function(event) {
            event.preventDefault();
            event.stopPropagation();

            const jsonValue = $('#newSettingJsonValue').is(':checked');
            const value = $('#newSettingValue').val().trim();
            const valueField = $('#newSettingValue')[0];
            const valueFeedbackEl = $('#newSettingValue').siblings('.invalid-feedback');

            valueField.setCustomValidity('');
            valueFeedbackEl.text('Please enter a value.');

            if (jsonValue && value && !events.isValidJson(value)) {
                valueField.setCustomValidity('Invalid JSON format.');
                valueFeedbackEl.text('Invalid JSON format.');
            }

            addSettingForm.addClass('was-validated');

            if (event.target.checkValidity()) {
                events.createSetting();
            }

            return false;
        });

        editSettingForm.on('submit', function(event) {
            event.preventDefault();
            event.stopPropagation();

            const isJsonValue = $('#editSettingJsonValue').val() === 'true';
            const value = $('#editSettingValue').val();
            const valueField = $('#editSettingValue')[0];
            const valueFeedback = $('#editSettingValue').siblings('.invalid-feedback');

            valueField.setCustomValidity('');

            if (isJsonValue && value && !events.isValidJson(value)) {
                valueField.setCustomValidity('Invalid JSON format.');
                valueFeedback.text('Invalid JSON format.');
            }

            editSettingForm.addClass('was-validated');

            if (event.target.checkValidity()) {
                events.updateSetting();
            }

            return false;
        });
    },

    modalEvents: () => {
        addSettingModal.on('hidden.bs.modal', function() {
            addSettingForm.removeClass('was-validated');
            addSettingForm[0].reset();
            $('#newSettingValue')[0].setCustomValidity('');
            $('#newSettingValue').siblings('.invalid-feedback').text('Please enter a value.');
        });

        editSettingModal.on('hidden.bs.modal', function() {
            editSettingForm.removeClass('was-validated');
            $('#editSettingValue')[0].setCustomValidity('');
            $('#editSettingValue').siblings('.invalid-feedback').text('Invalid JSON format.');
        });
    },

    bindEvents: () => {
        // Filter button click
        $('#filterBtn').on('click', function() {
            settingsTable.ajax.reload();
        });

        // Clear filter button click
        $('#clearFilterBtn').on('click', function() {
            $('#keyFilter').val('');
            settingsTable.ajax.reload();
        });

        // Enter key on search
        $('#keyFilter').on('keypress', function(e) {
            if (e.which === 13) {
                settingsTable.ajax.reload();
            }
        });

        // Page length change
        $('#datatableEntries').on('change', function() {
            settingsTable.page.len($(this).val()).draw();
        });

        // Edit button click (delegated)
        $(document).on('click', '.edit-setting-btn', function() {
            const key = $(this).data('key');
            events.showEditModal(key);
        });

        $('#formatJsonBtn').on('click', function() {
            events.formatJson();
        });

        // Real-time JSON validation when toggle is switched ON (Add Setting)
        $('#newSettingJsonValue').on('change', function() {
            const isChecked = $(this).is(':checked');
            const value = $('#newSettingValue').val().trim();
            const valueField = $('#newSettingValue')[0];
            const valueFeedback = $('#newSettingValue').siblings('.invalid-feedback');

            if (isChecked && value && !events.isValidJson(value)) {
                valueField.setCustomValidity('Invalid JSON format.');
                valueFeedback.text('Invalid JSON format.');
                addSettingForm.addClass('was-validated');
            } else {
                valueField.setCustomValidity('');
                valueFeedback.text('Please enter a value.');
            }
        });

        // Real-time JSON validation as user types (Add Setting)
        $('#newSettingValue').on('input', function() {
            const jsonValue = $('#newSettingJsonValue').is(':checked');
            const value = $(this).val().trim();
            const valueField = this;
            const valueFeedback = $(this).siblings('.invalid-feedback');

            if (jsonValue && value && !events.isValidJson(value)) {
                valueField.setCustomValidity('Invalid JSON format.');
                valueFeedback.text('Invalid JSON format.');
                addSettingForm.addClass('was-validated');
            } else {
                valueField.setCustomValidity('');
                valueFeedback.text('Please enter a value.');
            }
        });

        // Real-time JSON validation as user types (Edit Setting)
        $('#editSettingValue').on('input', function() {
            const isJsonValue = $('#editSettingJsonValue').val() === 'true';
            const value = $(this).val().trim();
            const valueField = this;
            const valueFeedback = $(this).siblings('.invalid-feedback');

            if (isJsonValue && value && !events.isValidJson(value)) {
                valueField.setCustomValidity('Invalid JSON format.');
                valueFeedback.text('Invalid JSON format.');
                editSettingForm.addClass('was-validated');
            } else {
                valueField.setCustomValidity('');
                valueFeedback.text('Invalid JSON format.');
            }
        });
    },

    showEditModal: (key) => {
        $.ajax({
            type: "GET",
            url: `/api/admin/system-settings/key/${encodeURIComponent(key)}`,
            success: function(setting) {
                editSettingForm.removeClass('was-validated');
                $('#editSettingValue')[0].setCustomValidity('');
                $('#editSettingValue').siblings('.invalid-feedback').text('Invalid JSON format.');

                $('#editSettingKey').val(setting.key);
                $('#editSettingKeyDisplay').val(setting.key);
                $('#editSettingDescription').text(setting.description || 'No description');
                $('#editSettingJsonValue').val(setting.jsonValue ? 'true' : 'false');
                $('#editSettingEnabled').prop('checked', setting.enabled);

                toggleElementsVisibility(['editJsonBadge', 'editJsonHint', 'formatJsonBtn'], setting.jsonValue);
                // A JSON blob needs the room; a whole number or a true/false does not, and a
                // ten-row box for a one-character value pushed Save Changes down the modal.
                $('#editSettingValue').attr('rows', setting.jsonValue ? 12 : 4);

                let formattedValue = setting.value || '';
                if (setting.jsonValue && formattedValue) {
                    try {
                        const parsed = JSON.parse(setting.value);
                        formattedValue = JSON.stringify(parsed, null, 2);
                    } catch (e) {
                        // Not valid JSON, use as-is
                    }
                }

                $('#editSettingValue').val(formattedValue);
                editSettingModal.modal('show');
            },
            error: function(xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to load setting details');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    createSetting: () => {
        const key = $('#newSettingKey').val().trim();
        const value = $('#newSettingValue').val().trim();
        const description = $('#newSettingDescription').val().trim();
        const jsonValue = $('#newSettingJsonValue').is(':checked');

        $.ajax({
            type: "POST",
            url: "/api/admin/system-settings",
            contentType: "application/json",
            data: JSON.stringify({
                key: key,
                value: value,
                description: description,
                jsonValue: jsonValue
            }),
            beforeSend: function () {
                disableFormSubmit(true, $('#addSettingSubmitBtn'));
                disableFormSubmit(true, addSettingCancelBtn);
            },
            success: function(response) {
                displayToaster('Success', 'Setting created successfully', 'success');
                addSettingModal.modal('hide');
                settingsTable.ajax.reload();
            },
            error: function(xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to create setting');
                showValueFieldError(addSettingForm, '#newSettingValue', message);
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#addSettingSubmitBtn'));
                disableFormSubmit(false, addSettingCancelBtn);
            }
        });
    },

    updateSetting: () => {
        const key = $('#editSettingKey').val();
        const value = $('#editSettingValue').val();
        const enabled = $('#editSettingEnabled').is(':checked');

        $.ajax({
            type: "PUT",
            url: `/api/admin/system-settings/key/${encodeURIComponent(key)}`,
            contentType: "application/json",
            data: JSON.stringify({ value: value, enabled: enabled }),
            beforeSend: function () {
                disableFormSubmit(true, $('#editSettingSubmitBtn'));
                disableFormSubmit(true, editSettingCancelBtn);
            },
            success: function(response) {
                displayToaster('Success', 'Setting updated successfully', 'success');
                editSettingModal.modal('hide');
                settingsTable.ajax.reload();
            },
            error: function(xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update setting');
                showValueFieldError(editSettingForm, '#editSettingValue', message);
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#editSettingSubmitBtn'));
                disableFormSubmit(false, editSettingCancelBtn);
            }
        });
    },

    formatJson: () => {
        const textarea = $('#editSettingValue');
        const valueField = textarea[0];
        const value = textarea.val().trim();

        if (!value) return;

        try {
            const parsed = JSON.parse(value);
            textarea.val(JSON.stringify(parsed, null, 2));
            valueField.setCustomValidity('');
            displayToaster('Success', 'JSON formatted', 'success');
        } catch (e) {
            valueField.setCustomValidity('Invalid JSON format.');
            editSettingForm.addClass('was-validated');
            displayToaster('Request failed', 'Invalid JSON: ' + e.message, 'error');
        }
    },

    isValidJson: (str) => {
        if (!str) return true;
        try {
            JSON.parse(str);
            return true;
        } catch (e) {
            return false;
        }
    }
}

// escapeHtml is provided globally by helper.js — no local copy needed.
