/*
 * Profile Access — one login reaching several profiles.
 *
 * Shared by the corporate USER page and the individual DETAILS page. An individual has exactly one user
 * and therefore no user page of its own, so the card is mounted on its details page instead; the API
 * (/api/back-office/client/{clientId}/user/{userId}/profile-access) is keyed on the USER and never cares
 * which kind of client it is looking at.
 *
 * Requires the page to define the globals `clientId` and `userId`, and to include
 * fragments/profile-access :: profileAccessCard + profileAccessModals. No-ops when the card is absent
 * (the feature flag is off), so it is safe to load unconditionally.
 *
 * The four permission-matrix helpers at the bottom are deliberately private copies of the ones in
 * corporate-user.js: keeping them here makes this file self-contained with no load-order dependency, at
 * the cost of ~40 duplicated lines. Hoist both sets into helper.js when one more page needs them.
 */
let profileAccessSection, profileAccessTableBody;
let addLinkModal, addLinkForm, linkProfileSelect, addLinkSubmitBtn, addLinkCancelBtn, duplicateWarningBody;
let editLinkModal, editLinkForm, editLinkSubmitBtn, editLinkCancelBtn;
let profileAccessRows = [];

const profileAccessSetup = {
    bindProfileAccessUI: () => {
        profileAccessSection = $('#profileAccessSection');
        profileAccessTableBody = $('#profileAccessTableBody');

        addLinkModal = $('#addLinkModal');
        addLinkForm = $('#addLinkForm');
        linkProfileSelect = $('#linkProfileSelect');
        addLinkSubmitBtn = $('#addLinkSubmitBtn');
        addLinkCancelBtn = $('#addLinkCancelBtn');
        duplicateWarningBody = $('#duplicateWarningBody');

        editLinkModal = $('#editLinkModal');
        editLinkForm = $('#editLinkForm');
        editLinkSubmitBtn = $('#editLinkSubmitBtn');
        editLinkCancelBtn = $('#editLinkCancelBtn');
    },

    // The profile picker lists the full participant roster — unusable as a plain scroll-through select.
    // Tom Select makes it type-to-search. Options are AJAX-loaded per open (populateProfileSelect), so we
    // init the empty widget here and feed it options later. Guard on presence: the profile-access card is
    // feature-gated, but the modal renders regardless, so the element is normally here.
    initProfileSelect: () => {
        if (!linkProfileSelect.length || linkProfileSelect[0].tomselect) {
            return;
        }
        new TomSelect('#linkProfileSelect', {
            placeholder: 'Search for a profile by name…',
            allowEmptyOption: true,
            maxOptions: null,
            sortField: {field: 'text', direction: 'asc'}
        });
    },

    profileAccessEvents: () => {
        // Fresh state every time the Add modal opens — a stale profile/tick set from a
        // previous open would silently grant the wrong access.
        addLinkModal.on('show.bs.modal', function () {
            profileAccessHelpers.resetAddLinkModal();
            profileAccessEventsApi.loadLinkableProfiles();
        });

        linkProfileSelect.on('change', function () {
            profileAccessEventsApi.checkDuplicates($(this).val());
        });

        addLinkForm.on('submit', function (e) {
            e.preventDefault();
            profileAccessEventsApi.grantProfileAccess();
        });

        editLinkForm.on('submit', function (e) {
            e.preventDefault();
            profileAccessEventsApi.updateProfileAccess();
        });

        // Delegated — rows are re-rendered after every change
        profileAccessTableBody.on('click', '.js-edit-link', function () {
            profileAccessHelpers.openEditLinkModal($(this).data('link-id'));
        });

        profileAccessTableBody.on('click', '.js-suspend-link', function () {
            const linkId = $(this).data('link-id');
            const profileName = $(this).data('profile-name');
            confirmationPrompt(() => profileAccessEventsApi.setProfileAccessActive(linkId, false),
                'Suspend this access?',
                `The user will no longer be able to switch to ${profileName}. Their default profile is unaffected. You can restore this later.`);
        });

        profileAccessTableBody.on('click', '.js-restore-link', function () {
            profileAccessEventsApi.setProfileAccessActive($(this).data('link-id'), true);
        });

        profileAccessTableBody.on('click', '.js-remove-link', function () {
            const linkId = $(this).data('link-id');
            const profileName = $(this).data('profile-name');
            confirmationPrompt(() => profileAccessEventsApi.revokeProfileAccess(linkId),
                'Remove this access?',
                `This removes the user's access to ${profileName} and the rights they hold there. You can grant access again later.`);
        });

        // Mirror the server rule (view is added when initiate or approve is picked) in both matrices
        profileAccessHelpers.bindViewTransactionsRule($('#addLinkPermissions'));
        profileAccessHelpers.bindViewTransactionsRule($('#editLinkPermissions'));
    }
};

const profileAccessEventsApi = {
    profileAccessRowsUrl: () => `/api/back-office/client/${clientId}/user/${userId}/profile-access`,

    loadProfileAccess: () => {
        $.ajax({
            type: 'GET',
            url: profileAccessEventsApi.profileAccessRowsUrl(),
            success: function (response) {
                profileAccessRows = isNullOrUndefined(response) ? [] : response;
                profileAccessHelpers.renderProfileLinks(profileAccessRows);
            },
            error: function (xhr) {
                // 403 = the feature is switched off for this environment. Nothing to
                // manage, so take the whole card (and its menu entry) off the page
                // rather than showing an error the operator can do nothing about.
                if (xhr.status === 403) {
                    toggleElementsVisibility(['profileAccessSection', 'profileAccessNavItem']);
                    return;
                }
                profileAccessHelpers.renderProfileAccessMessage('Could not load profile access. Refresh the page to try again.');
                const message = getSafeErrorMessage(xhr, 'Failed to load profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    loadLinkableProfiles: () => {
        $.ajax({
            type: 'GET',
            url: `${profileAccessEventsApi.profileAccessRowsUrl()}/linkable-profiles`,
            success: function (response) {
                profileAccessHelpers.populateProfileSelect(isNullOrUndefined(response) ? [] : response);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to load profiles. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    checkDuplicates: (participantId) => {
        toggleElementVisibility('duplicateWarning');

        if (!participantId) {
            return;
        }

        $.ajax({
            type: 'GET',
            url: `${profileAccessEventsApi.profileAccessRowsUrl()}/duplicates`,
            data: { participantId: participantId },
            success: function (response) {
                profileAccessHelpers.renderDuplicateWarning(response, profileAccessHelpers.selectedProfileName());
            },
            error: function () {
                // A failed duplicate check must not block the grant — the warning is advisory.
                console.error('Duplicate profile check failed for participant ' + participantId);
            }
        });
    },

    grantProfileAccess: () => {
        const ts = profileAccessHelpers.profileSelectInstance();
        const participantId = ts ? ts.getValue() : linkProfileSelect.val();

        if (!participantId) {
            profileAccessHelpers.markProfileSelectInvalid(true);
            displayToaster('Validation error', 'Please choose a profile', 'error');
            return;
        }
        profileAccessHelpers.markProfileSelectInvalid(false);

        disableFormSubmit(true, addLinkSubmitBtn);
        disableFormSubmit(true, addLinkCancelBtn);

        $.ajax({
            type: 'POST',
            url: profileAccessEventsApi.profileAccessRowsUrl(),
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                participantId: participantId,
                permissions: profileAccessHelpers.collectPermissions($('#addLinkPermissions'))
            }),
            success: function (response) {
                addLinkModal.modal('hide');
                displayChangeOutcome(response, 'Profile access granted');
                profileAccessEventsApi.loadProfileAccess();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to grant profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, addLinkSubmitBtn);
                disableFormSubmit(false, addLinkCancelBtn);
            }
        });
    },

    updateProfileAccess: () => {
        const linkId = editLinkForm.data('link-id');

        disableFormSubmit(true, editLinkSubmitBtn);
        disableFormSubmit(true, editLinkCancelBtn);

        $.ajax({
            type: 'PUT',
            url: `${profileAccessEventsApi.profileAccessRowsUrl()}/${linkId}/permissions`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ permissions: profileAccessHelpers.collectPermissions($('#editLinkPermissions')) }),
            success: function (response) {
                editLinkModal.modal('hide');
                displayChangeOutcome(response, 'Profile access updated');
                profileAccessEventsApi.loadProfileAccess();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, editLinkSubmitBtn);
                disableFormSubmit(false, editLinkCancelBtn);
            }
        });
    },

    setProfileAccessActive: (linkId, active) => {
        $.ajax({
            type: 'PUT',
            url: `${profileAccessEventsApi.profileAccessRowsUrl()}/${linkId}/status`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ active: active }),
            success: function (response) {
                displayChangeOutcome(response, active ? 'Profile access restored' : 'Profile access suspended');
                profileAccessEventsApi.loadProfileAccess();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    revokeProfileAccess: (linkId) => {
        $.ajax({
            type: 'DELETE',
            url: `${profileAccessEventsApi.profileAccessRowsUrl()}/${linkId}`,
            success: function (response) {
                displayChangeOutcome(response, 'Profile access removed');
                profileAccessEventsApi.loadProfileAccess();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to remove profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

};

const profileAccessHelpers = {
    profileSelectInstance: () => linkProfileSelect.length ? linkProfileSelect[0].tomselect : null,

    // Invalid styling must land on the Tom Select wrapper (it inherits form-select) to be visible.
    markProfileSelectInvalid: (invalid) => {
        const ts = profileAccessHelpers.profileSelectInstance();
        const target = ts ? $(ts.wrapper) : linkProfileSelect;
        target.toggleClass('is-invalid', invalid);
    },

    resetAddLinkModal: () => {
        const ts = profileAccessHelpers.profileSelectInstance();
        if (ts) {
            ts.clear(true);   // silent — no change event, so the duplicate check doesn't fire on reset
        }
        profileAccessHelpers.markProfileSelectInvalid(false);
        profileAccessHelpers.applyPermissionsToMatrix($('#addLinkPermissions'), []);
        toggleElementVisibility('duplicateWarning');
    },

    selectedProfileName: () => {
        const ts = profileAccessHelpers.profileSelectInstance();
        if (!ts) {
            return '';
        }
        const value = ts.getValue();
        return value && ts.options[value] ? ts.options[value].text : '';
    },

    openEditLinkModal: (linkId) => {
        const link = profileAccessRows.find(candidate => candidate.linkId === linkId);
        if (isNullOrUndefined(link)) {
            return;
        }

        editLinkForm.data('link-id', linkId);
        $('#editLinkProfileName').text(link.participantName);
        profileAccessHelpers.applyPermissionsToMatrix($('#editLinkPermissions'), link.permissions);
        editLinkModal.modal('show');
    },

    populateProfileSelect: (profiles) => {
        const ts = profileAccessHelpers.profileSelectInstance();
        if (!ts) {
            return;
        }

        // Rebuild the option set from scratch each open — a stale roster could offer a profile the user
        // has since been linked to. Clear silently so no change event fires mid-rebuild.
        ts.clear(true);
        ts.clearOptions();
        profiles.forEach(function (profile) {
            const type = profileAccessHelpers.humanize(profile.participantType);
            ts.addOption({
                value: profile.id,
                text: type ? `${profile.name} (${type})` : profile.name
            });
        });
        ts.refreshOptions(false);
    },

    renderDuplicateWarning: (duplicates, profileName) => {
        if (isNullOrUndefined(duplicates) || duplicates.length === 0) {
            toggleElementVisibility('duplicateWarning');
            return;
        }

        const items = duplicates.map(function (duplicate) {
            const matchedOn = [];
            if (duplicate.matchedOnEmail) {
                matchedOn.push('email address');
            }
            if (duplicate.matchedOnMsisdn) {
                matchedOn.push('mobile number');
            }
            const inactiveNote = duplicate.active ? '' : ', currently inactive';

            return '<li>Someone at <strong>' + escapeHtml(profileName) + '</strong> already uses this '
                + escapeHtml(matchedOn.join(' and ') || 'email address or mobile number')
                + ' (<strong>' + escapeHtml(duplicate.fullName) + '</strong>' + escapeHtml(inactiveNote) + ').</li>';
        });

        duplicateWarningBody.html(
            '<span class="d-block fw-semibold mb-1">Possible duplicate profile</span>'
            + '<ul class="mb-1 ps-3">' + items.join('') + '</ul>'
            + '<span class="d-block fs-6">They may be this person\'s separate login for that profile. '
            + 'Grant the access, then deactivate the duplicate. Nothing is merged automatically.</span>');

        toggleElementVisibility('duplicateWarning', true);
    },

    renderProfileAccessMessage: (message) => {
        profileAccessTableBody.empty()
            .append($('<tr>').append(
                $('<td>').attr('colspan', 5).addClass('text-center text-muted py-4').text(message)));
    },

    renderProfileLinks: (links) => {
        if (links.length === 0) {
            profileAccessHelpers.renderProfileAccessMessage('This user can only sign in to their own profile. Grant access to add another.');
            return;
        }

        profileAccessTableBody.empty();
        links.forEach(function (link) {
            profileAccessTableBody.append(profileAccessHelpers.buildProfileAccessRow(link));
        });

        // Stamp column headers onto the cells so the table reflows into cards on phones
        applyMobileCardLabels('#profileAccessTable');
    },

    buildProfileAccessRow: (link) => {
        const row = $('<tr>');

        // Profile — name, then the kind of profile beneath it. The type is an attribute OF the profile, not
        // an independent fact, so it belongs in this cell rather than owning a column of its own.
        // .text() throughout, so user-entered names are never parsed as HTML.
        // ONE child per cell. The shared mobile card layer turns each td into a flex row with
        // flex-wrap:nowrap (label left, value right), so several children become several un-wrappable
        // flex items and the card scrolls sideways at 375px. Wrapping keeps that to a single item.
        const profile = $('<td>');
        const profileBody = $('<div>');
        const nameLine = $('<span>').addClass('d-block text-dark').text(link.participantName);
        if (link.home) {
            nameLine.append($('<span>').addClass('badge bg-soft-dark text-dark ms-2').text('Default'));
        }
        profileBody.append(nameLine);
        profileBody.append($('<small>').addClass('text-muted').text(profileAccessHelpers.humanize(link.participantType)));
        row.append(profile.append(profileBody));

        // Access — one badge per granted permission
        const access = $('<td>');
        // Badges live inside ONE wrapper that is allowed to wrap — see the note above.
        const accessBody = $('<div>').addClass('d-flex flex-wrap gap-1 justify-content-end justify-content-md-start');
        const permissions = isNullOrUndefined(link.permissions) ? [] : link.permissions;
        if (permissions.length === 0) {
            // A link with no permissions is legitimate — it grants sign-in and nothing else. Say so, rather
            // than leaving a dash the reader has to interpret.
            accessBody.append($('<small>').addClass('text-muted').text('Sign-in only'));
        } else {
            permissions.forEach(function (permission) {
                accessBody.append($('<span>').addClass('badge bg-soft-primary text-primary')
                    .text(profileAccessHelpers.humanize(permission)));
            });
        }
        row.append(access.append(accessBody));

        row.append($('<td>').append(link.active
            ? $('<span>').addClass('badge bg-soft-success text-success').text('ACTIVE')
            : $('<span>').addClass('badge bg-soft-danger text-danger').text('SUSPENDED')));

        // Granted — when, and by whom. One fact (where this access came from), so one column.
        const granted = $('<td>');
        if (link.linked) {
            const grantedBody = $('<div>');
            grantedBody.append($('<span>').addClass('d-block text-nowrap')
                .text(moment(link.linked).format('DD MMM YYYY HH:mm')));
            // The operator's NAME. A raw user id here tells the next person reading this nothing.
            if (link.linkedByName) {
                grantedBody.append($('<small>').addClass('d-block text-muted').text('by ' + link.linkedByName));
            }
            granted.append(grantedBody);
        } else {
            granted.text('—');
        }
        row.append(granted);

        row.append(profileAccessHelpers.buildProfileAccessActions(link));

        return row;
    },

    // The default profile is the user's OWN membership: it lives on the user record, not on a link, so it
    // cannot be suspended or removed here. A bare "—" left the operator with no idea where to change it —
    // point them at the System Permissions card, which is the thing that actually governs it.
    //
    // That card only exists on the corporate USER page. An individual's mandate is fixed and its details
    // page has no #permissionsSection, so linking there would scroll nowhere — say so in words instead.
    buildProfileAccessActions: (link) => {
        const actions = $('<td>');

        if (link.home) {
            if ($('#permissionsSection').length === 0) {
                return actions.append($('<span>')
                    .addClass('fs-6 text-muted')
                    .text('Fixed for an individual'));
            }
            return actions.append($('<a>')
                .attr('href', '#permissionsSection')
                .addClass('fs-6 text-primary')
                .text('Manage in System Permissions'));
        }

        // Same one-child rule as the other cells — the buttons wrap inside this box, not against the td,
        // which is what keeps the mobile card from scrolling sideways.
        const box = $('<div>').addClass('d-flex flex-wrap gap-1 justify-content-end justify-content-md-start');

        box.append($('<button>').attr('type', 'button')
            .addClass('btn btn-sm btn-soft-warning js-edit-link')
            .attr('data-link-id', link.linkId)
            .html('<i class="bi-pencil me-1"></i>Edit access'));

        if (link.active) {
            box.append($('<button>').attr('type', 'button')
                .addClass('btn btn-sm btn-soft-warning js-suspend-link')
                .attr('data-link-id', link.linkId)
                .attr('data-profile-name', link.participantName)
                .html('<i class="bi-pause-circle me-1"></i>Suspend'));
        } else {
            box.append($('<button>').attr('type', 'button')
                .addClass('btn btn-sm btn-soft-success js-restore-link')
                .attr('data-link-id', link.linkId)
                .html('<i class="bi-play-circle me-1"></i>Restore'));
        }

        box.append($('<button>').attr('type', 'button')
            .addClass('btn btn-sm btn-soft-danger js-remove-link')
            .attr('data-link-id', link.linkId)
            .attr('data-profile-name', link.participantName)
            .html('<i class="bi-trash me-1"></i>Remove'));

        return actions.append(box);
    },

    humanize: (value) => isNullOrUndefined(value) ? '' : String(value).replaceAll('_', ' '),

    // VIEW_TRANSACTIONS is force-ticked and disabled once initiate/approve is on.
    collectPermissions: ($matrix) => {
        const permissions = [];
        $matrix.find('input[type="checkbox"]:checked').each(function () {
            const permission = $(this).data('permission');
            if (permission) {
                permissions.push(permission);
            }
        });
        return permissions;
    },

    // Mirrors the server rule inside a link matrix: view is implied by initiate/approve
    bindViewTransactionsRule: ($matrix) => {
        const initiateToggle = $matrix.find('[data-permission="INITIATE_TRANSACTION"]');
        const approveToggle = $matrix.find('[data-permission="APPROVE_TRANSACTION"]');
        const viewToggle = $matrix.find('[data-permission="VIEW_TRANSACTIONS"]');

        const enforce = () => {
            if (initiateToggle.is(':checked') || approveToggle.is(':checked')) {
                viewToggle.prop('checked', true).prop('disabled', true);
            } else {
                viewToggle.prop('disabled', false);
            }
        };

        initiateToggle.on('change', enforce);
        approveToggle.on('change', enforce);
        $matrix.data('enforce-view-rule', enforce);
        enforce();
    },

    // Tick a matrix from a permission list, then re-apply the view rule
    applyPermissionsToMatrix: ($matrix, permissions) => {
        const granted = isNullOrUndefined(permissions) ? [] : permissions;
        $matrix.find('input[type="checkbox"]').each(function () {
            const toggle = $(this);
            toggle.prop('disabled', false)
                .prop('checked', granted.indexOf(toggle.data('permission')) !== -1);
        });

        const enforce = $matrix.data('enforce-view-rule');
        if (typeof enforce === 'function') {
            enforce();
        }
    },

    // Tom Select hides the native <select> and renders its own control, so read/clear/validate all go
    // through the instance, not the element's .val()/option:selected.
};

// Initialization. bindProfileAccessUI() is called first and every later step no-ops when the card is
// absent, so loading this file on a page without the fragment (or with the feature flag off) is safe.
$(document).ready(function () {
    profileAccessSetup.bindProfileAccessUI();

    if (profileAccessSection.length === 0) {
        return;
    }

    initializeCsrf();
    profileAccessSetup.initProfileSelect();
    profileAccessSetup.profileAccessEvents();
    profileAccessEventsApi.loadProfileAccess();
});
