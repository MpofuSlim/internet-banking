/**
 * Feature exceptions card — shared by the corporate and individual client detail pages.
 *
 * Self-contained on purpose: both pages already load their own controller which declares
 * page-scoped `setup` / `events` / `helpers`, so this file keeps everything inside one namespace
 * rather than adding globals that would collide.
 *
 * Reads the `clientId` global each detail page inlines, and the client's type label from the card's
 * data-type-label. No-ops when the card is absent.
 */
const ClientFeatureExceptions = (function () {

    let card, tableBody, typeLabel, canManage;

    function load() {
        $.ajax({
            type: 'GET',
            url: `/api/admin/client-features/client/${clientId}`,
            success: function (response) {
                if (isNullOrUndefined(response) || response.length === 0) {
                    toggleElementVisibility('featureExceptionsLoader');
                    toggleElementVisibility('featureExceptionsEmpty', true);
                    return;
                }

                render(response);
                toggleElementVisibility('featureExceptionsLoader');
            },
            error: function (xhr) {
                toggleElementVisibility('featureExceptionsLoader');
                toggleElementVisibility('featureExceptionsEmpty', true);

                const message = getSafeErrorMessage(xhr, 'Failed to load feature exceptions.');
                displayToaster('Request failed', message, 'error');
            }
        });
    }

    function save(feature, override) {
        $.ajax({
            type: 'PUT',
            url: `/api/admin/client-features/client/${clientId}`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ feature: feature, override: override }),
            success: function (response) {
                render(response);
                displayToaster('Request processed', 'Feature exception updated', 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update the feature exception.');
                displayToaster('Request failed', message, 'error');

                // Put the control back to what the server actually holds.
                load();
            }
        });
    }

    function render(exceptions) {
        tableBody.empty();

        exceptions.forEach(function (row) {
            const tr = $('<tr></tr>');
            tr.append(
                '<td>' +
                '<span class="d-block fw-semibold">' + escapeHtml(row.label) + '</span>' +
                '<span class="d-block small text-secondary">' + escapeHtml(row.description) + '</span>' +
                '</td>' +
                '<td>' + select(row) + '</td>'
            );

            tableBody.append(tr);
        });
    }

    function select(row) {
        const id = 'exception-' + row.feature;
        const inherited = row.typeEnabled ? 'available' : 'not available';
        const selected = (value) => row.override === value ? ' selected' : '';

        // Read-only staff see the state but cannot change it — the PUT needs SYSTEM_SETTINGS_MANAGE, so an
        // enabled control would only ever 403 and snap back.
        // min-width, not just the column width: the table lays out automatically and the feature
        // descriptions win the tug-of-war, squeezing the control until "Follow corporates (available)"
        // reads "Follow corporates (availa…". The floor is on the control so it cannot be squeezed.
        // 17rem fits the longest option in full; keep in step with the th width in the fragment.
        return '<select class="form-select form-select-sm w-100 js-exception-select"' +
            ' style="min-width: 17rem;"' +
            ' id="' + id + '" data-feature="' + row.feature + '"' +
            (canManage ? '' : ' disabled') +
            ' aria-label="Availability of ' + escapeHtml(row.label) + ' for this client">' +
            '<option value=""' + (row.override === null ? ' selected' : '') + '>' +
            'Follow ' + escapeHtml(typeLabel) + ' (' + inherited + ')</option>' +
            '<option value="true"' + selected(true) + '>Available for this client</option>' +
            '<option value="false"' + selected(false) + '>Not available for this client</option>' +
            '</select>';
    }

    function init() {
        card = $('#featureExceptionsCard');

        if (card.length === 0) {
            return;
        }

        tableBody = $('#featureExceptionsTableBody');
        typeLabel = card.data('type-label') || 'this client type';
        canManage = card.data('can-manage') === true || card.data('can-manage') === 'true';

        // Delegated: the rows are rendered after this binding runs.
        tableBody.on('change', '.js-exception-select', function () {
            const value = $(this).val();

            // '' clears the exception — the row is removed rather than stored as false, so a later
            // change to the type-level rule still reaches this client.
            save($(this).data('feature'), value === '' ? null : value === 'true');
        });

        load();
    }

    return { init: init };
})();

$(document).ready(function () {
    ClientFeatureExceptions.init();
});
