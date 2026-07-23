let featuresTableBody, featuresSaveBtn, featuresResetBtn;
let loadedMatrix = [];

const setup = {
    bindUI: () => {
        featuresTableBody = $('#clientFeaturesTableBody');
        featuresSaveBtn = $('#featuresSaveBtn');
        featuresResetBtn = $('#featuresResetBtn');
    },
    bindEvents: () => {
        featuresSaveBtn.on('click', function () {
            events.saveMatrix();
        });

        featuresResetBtn.on('click', function () {
            helpers.render(loadedMatrix);
            helpers.setDirty(false);
        });

        // Delegated: the rows are rendered after this binding runs.
        featuresTableBody.on('change', '.js-feature-toggle', function () {
            helpers.setDirty(true);
        });
    },
    loadData: () => {
        events.loadMatrix();
    }
}

const events = {
    loadMatrix: () => {
        $.ajax({
            type: 'GET',
            url: '/api/admin/client-features',
            success: function (response) {
                if (isNullOrUndefined(response) || response.length === 0) {
                    toggleElementVisibility('clientFeaturesLoader');
                    toggleElementVisibility('clientFeaturesEmpty', true);
                    return;
                }

                loadedMatrix = response;
                helpers.render(response);
                helpers.setDirty(false);
                toggleElementVisibility('clientFeaturesLoader');
            },
            error: function (xhr) {
                toggleElementVisibility('clientFeaturesLoader');
                toggleElementVisibility('clientFeaturesEmpty', true);

                const message = getSafeErrorMessage(xhr, 'Failed to load client features.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },
    saveMatrix: () => {
        const matrix = helpers.readMatrix();

        $.ajax({
            type: 'PUT',
            url: '/api/admin/client-features',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(matrix),
            beforeSend: function () {
                disableFormSubmit(true, featuresSaveBtn, featuresResetBtn);
            },
            success: function (response) {
                loadedMatrix = response;
                helpers.render(response);
                helpers.setDirty(false);

                displayToaster('Request processed', 'Client features updated', 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update client features.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, featuresSaveBtn, featuresResetBtn);
            }
        });
    }
}

const helpers = {
    render: (matrix) => {
        featuresTableBody.empty();

        matrix.forEach(function (row) {
            const exception = row.clientOverridable
                ? '<span class="badge bg-soft-secondary text-secondary ms-2">Exceptions allowed</span>'
                : '';

            const tr = $('<tr></tr>');

            tr.append(
                '<td>' +
                '<span class="d-block fw-semibold">' + escapeHtml(row.label) + exception + '</span>' +
                '<span class="d-block small text-secondary">' + escapeHtml(row.description) + '</span>' +
                '</td>' +
                helpers.toggleCell(row.feature, 'CORPORATE', row.corporateEnabled) +
                helpers.toggleCell(row.feature, 'INDIVIDUAL', row.individualEnabled)
            );

            featuresTableBody.append(tr);
        });
    },
    toggleCell: (feature, type, enabled) => {
        const id = 'feature-' + feature + '-' + type;
        // data-label carries the column header down to the phone layout, where the row stacks and the
        // header row is hidden — without it a switch would sit there naming neither client type.
        const columnLabel = type.charAt(0) + type.slice(1).toLowerCase();

        return '<td class="text-center feature-toggle-cell" data-label="' + columnLabel + '">' +
            '<div class="form-check form-switch d-inline-flex">' +
            '<input class="form-check-input js-feature-toggle" type="checkbox"' +
            ' id="' + id + '" data-feature="' + feature + '" data-type="' + type + '"' +
            (enabled ? ' checked' : '') + '>' +
            '<label class="form-check-label visually-hidden" for="' + id + '">' +
            escapeHtml(feature) + ' for ' + escapeHtml(type) + '</label>' +
            '</div>' +
            '</td>';
    },
    readMatrix: () => {
        return loadedMatrix.map(function (row) {
            return {
                feature: row.feature,
                corporateEnabled: $('#feature-' + row.feature + '-CORPORATE').is(':checked'),
                individualEnabled: $('#feature-' + row.feature + '-INDIVIDUAL').is(':checked')
            };
        });
    },
    // Save stays disabled until something actually changes, so an accidental click can't
    // re-submit the matrix (and log a no-op change) when nothing was touched.
    setDirty: (dirty) => {
        featuresSaveBtn.prop('disabled', !dirty);
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.bindEvents();
    initializeCsrf();
    setup.loadData();
});
