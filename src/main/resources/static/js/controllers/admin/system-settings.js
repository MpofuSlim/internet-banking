/**
 * Admin System Settings Controller
 */
const addSettingForm = $('#addSettingForm');
const editSettingForm = $('#editSettingForm');
const addSettingModal = $('#addSettingModal');
const editSettingModal = $('#editSettingModal');

let settingsTable = null;

$(document).ready(function() {
    initializeCsrf();
    events.initializeComponents();
    events.initDataTable();
    events.onFormSubmit();
    events.modalEvents();
    events.bindEvents();
});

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
                        return '<button class="btn btn-sm btn-white edit-setting-btn" data-key="' + escapeHtml(data) + '">' +
                            '<i class="bi-pencil"></i> Edit</button>';
                    }
                }
            ],
            pageLength: 10,
            ordering: false,
            searching: false,
            language: {
                zeroRecords: '<div class="text-center p-4"><p class="mb-0">No settings found</p></div>',
                processing: '<div class="spinner-border text-primary" role="status"><span class="visually-hidden">Loading...</span></div>'
            },
            drawCallback: function(settings) {
                var info = this.api().page.info();
                $('#datatableWithPaginationInfoTotalQty').text(info.recordsTotal);
            }
        });
    },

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

                $('#editSettingKey').val(setting.key);
                $('#editSettingKeyDisplay').val(setting.key);
                $('#editSettingDescription').text(setting.description || 'No description');
                $('#editSettingJsonValue').val(setting.jsonValue ? 'true' : 'false');
                $('#editSettingEnabled').prop('checked', setting.enabled);

                if (setting.jsonValue) {
                    $('#editJsonBadge').show();
                    $('#editJsonHint').show();
                    $('#formatJsonBtn').show();
                } else {
                    $('#editJsonBadge').hide();
                    $('#editJsonHint').hide();
                    $('#formatJsonBtn').hide();
                }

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
                displayToaster('Error', 'Failed to load setting details', 'error');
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
            },
            success: function(response) {
                displayToaster('Success', 'Setting created successfully', 'success');
                addSettingModal.modal('hide');
                settingsTable.ajax.reload();
            },
            error: function(xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to create setting');
                displayToaster('Error', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#addSettingSubmitBtn'));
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
            },
            success: function(response) {
                displayToaster('Success', 'Setting updated successfully', 'success');
                editSettingModal.modal('hide');
                settingsTable.ajax.reload();
            },
            error: function(xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update setting');
                displayToaster('Error', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, $('#editSettingSubmitBtn'));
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
            displayToaster('Error', 'Invalid JSON: ' + e.message, 'error');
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

function escapeHtml(text) {
    if (!text) return '';
    const div = document.createElement('div');
    div.appendChild(document.createTextNode(text));
    return div.innerHTML;
}
