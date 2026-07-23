/**
 * Corporate User Detail Page - Update User Details & Permissions Handler
 * Handles AJAX form submission for updating user basic information and permissions.
 */

// DOM element references - User Details
let userDetailsForm, saveBasicInfoBtn;
let firstNameInput, lastNameInput, emailInput, mobileNumberInput, usernameInput;

// DOM element references - Permissions
let permissionsForm, savePermissionsBtn;

// DOM element references - User Options
let activateUserBtn, deactivateUserBtn, resetPasswordBtn, deleteUserBtn;

// DOM element references - Profile Access (multi-profile links)
let profileAccessSection, profileAccessTableBody;
let addLinkModal, addLinkForm, linkProfileSelect, addLinkSubmitBtn, addLinkCancelBtn, duplicateWarningBody;
let editLinkModal, editLinkForm, editLinkSubmitBtn, editLinkCancelBtn;

// Profile links currently on the page, keyed by link id — the source for the edit modal's ticks
let profileAccessRows = [];

// Field mapping: DTO field names to HTML element IDs
const fieldMap = {
    'firstName': 'firstName',
    'lastName': 'lastName',
    'email': 'email',
    'msisdn': 'mobileNumber',
    'username': 'username'
};

// Setup object - initialization
const setup = {
    bindUI: () => {
        setup.bindProfileAccessUI();
        // User details form elements
        userDetailsForm = $('#userDetailsForm');
        saveBasicInfoBtn = $('#saveBasicInfoBtn');
        firstNameInput = $('#firstName');
        lastNameInput = $('#lastName');
        emailInput = $('#email');
        mobileNumberInput = $('#mobileNumber');
        usernameInput = $('#username');

        // Permissions form elements
        permissionsForm = $('#permissionsForm');
        savePermissionsBtn = $('#savePermissionsBtn');

        // User options elements
        activateUserBtn = $('#activateUserBtn');
        deactivateUserBtn = $('#deactivateUserBtn');
        resetPasswordBtn = $('#resetPasswordBtn');
        deleteUserBtn = $('#deleteUserBtn');
    },

    onClickEvents: () => {
        activateUserBtn.on('click', function () {
            confirmationPrompt(() => events.updateUserStatus('ACTIVE'),
                'Activate user', 'They will be able to sign in again. Continue?');
        });

        deactivateUserBtn.on('click', function () {
            confirmationPrompt(() => events.updateUserStatus('INACTIVE'),
                'Deactivate user', 'They will be signed out and blocked from signing in until you reactivate them. Continue?');
        });

        resetPasswordBtn.on('click', function () {
            confirmationPrompt(() => events.initiatePasswordReset(),
                'Reset password', 'Send this user a password reset link? Their current password keeps working until they complete the reset.');
        });

        deleteUserBtn.on('click', function () {
            // Permanent action — always confirm first
            confirmationPrompt(events.deleteUser, 'Delete this user?',
                'This permanently removes the user and frees up their username. This cannot be undone.');
        });
    },

    onFormSubmit: () => {
        userDetailsForm.on('submit', function (e) {
            e.preventDefault();
            events.updateUserDetails();
        });

        permissionsForm.on('submit', function (e) {
            e.preventDefault();
            events.updateUserPermissions();
        });
    },

    initPermissionToggles: () => {
        // Scoped to #permissionsForm — the profile-link modals carry their own
        // data-permission toggles, and an unscoped selector would drive both matrices
        // (and misfire this section's badge/label updates on the modal switches).
        const initiateToggle = permissionsForm.find('[data-permission="INITIATE_TRANSACTION"]');
        const approveToggle = permissionsForm.find('[data-permission="APPROVE_TRANSACTION"]');
        const viewToggle = permissionsForm.find('[data-permission="VIEW_TRANSACTIONS"]');

        // Handler to enforce VIEW_TRANSACTIONS rule
        function enforceViewTransactionsRule() {
            const initiateChecked = initiateToggle.is(':checked');
            const approveChecked = approveToggle.is(':checked');

            if (initiateChecked || approveChecked) {
                // Force VIEW_TRANSACTIONS on and disable
                viewToggle.prop('checked', true).prop('disabled', true);
                helpers.updateToggleLabel(viewToggle, true);
                helpers.updateBadge(viewToggle, true);
            } else {
                // Enable VIEW_TRANSACTIONS for manual control
                viewToggle.prop('disabled', false);
            }
        }

        // Attach handlers to INITIATE and APPROVE toggles
        initiateToggle.on('change', enforceViewTransactionsRule);
        approveToggle.on('change', enforceViewTransactionsRule);

        // All toggles update their label and badge on change
        permissionsForm.find('.permission-toggle').on('change', function() {
            const isChecked = $(this).is(':checked');
            helpers.updateToggleLabel($(this), isChecked);
            helpers.updateBadge($(this), isChecked);
        });

        // Initial state check
        enforceViewTransactionsRule();
    },

    // ---------------------------------------------------------------------------
    // Profile access (multi-profile links)
    // ---------------------------------------------------------------------------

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
            helpers.resetAddLinkModal();
            events.loadLinkableProfiles();
        });

        linkProfileSelect.on('change', function () {
            events.checkDuplicates($(this).val());
        });

        addLinkForm.on('submit', function (e) {
            e.preventDefault();
            events.grantProfileAccess();
        });

        editLinkForm.on('submit', function (e) {
            e.preventDefault();
            events.updateProfileAccess();
        });

        // Delegated — rows are re-rendered after every change
        profileAccessTableBody.on('click', '.js-edit-link', function () {
            helpers.openEditLinkModal($(this).data('link-id'));
        });

        profileAccessTableBody.on('click', '.js-suspend-link', function () {
            const linkId = $(this).data('link-id');
            const profileName = $(this).data('profile-name');
            confirmationPrompt(() => events.setProfileAccessActive(linkId, false),
                'Suspend this access?',
                `The user will no longer be able to switch to ${profileName}. Their default profile is unaffected. You can restore this later.`);
        });

        profileAccessTableBody.on('click', '.js-restore-link', function () {
            events.setProfileAccessActive($(this).data('link-id'), true);
        });

        profileAccessTableBody.on('click', '.js-remove-link', function () {
            const linkId = $(this).data('link-id');
            const profileName = $(this).data('profile-name');
            confirmationPrompt(() => events.revokeProfileAccess(linkId),
                'Remove this access?',
                `This removes the user's access to ${profileName} and the rights they hold there. You can grant access again later.`);
        });

        // Mirror the server rule (view is added when initiate or approve is picked) in both matrices
        helpers.bindViewTransactionsRule($('#addLinkPermissions'));
        helpers.bindViewTransactionsRule($('#editLinkPermissions'));
    }
};

// Events object - AJAX calls and user interactions
const events = {
    updateUserDetails: () => {
        // Clear previous validation errors
        clearValidationErrors();

        // Get form data
        const formData = {
            firstName: firstNameInput.val().trim(),
            lastName: lastNameInput.val().trim(),
            email: emailInput.val().trim(),
            msisdn: mobileNumberInput.val().trim(),
            username: usernameInput.val().trim()
        };

        // Client-side validation
        if (!helpers.validateForm(formData)) {
            return;
        }

        // Disable submit button and show loading state
        disableFormSubmit(true, saveBasicInfoBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/${clientId}/user/${userId}/details`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function (response, textStatus, xhr) {
                // Update form with response (especially standardized msisdn and username)
                firstNameInput.val(response.firstName);
                lastNameInput.val(response.lastName);
                emailInput.val(response.email);
                mobileNumberInput.val(response.msisdn);
                if (response.credential && response.credential.username) {
                    usernameInput.val(response.credential.username);
                }

                displayToaster('Success', 'User details updated successfully', 'success');
            },
            error: function (xhr) {
                if (xhr.status === 400) {
                    if (xhr.responseText && xhr.responseText.includes('No changes detected')) {
                        displayToaster('No Changes', 'No changes were made to the user details', 'warning');
                    } else if (xhr.responseText && xhr.responseText.includes('Username already exists')) {
                        showFieldError('username', 'Username already exists');
                        displayToaster('Validation Error', 'Username already exists. Please choose a different username.', 'error');
                    } else if (xhr.responseJSON) {
                        displayServerValidationErrors(xhr.responseJSON, fieldMap);
                        displayToaster('Validation Error', 'Please correct the highlighted fields', 'error');
                    } else{
                        displayToaster('Error', 'Failed to update user details. Please try again.', 'error');
                    }
                } else if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Error', 'Failed to update user details. Please try again.', 'error');
                }
            },
            complete: function () {
                disableFormSubmit(false, saveBasicInfoBtn);
            }
        });
    },

    updateUserPermissions: () => {
        // Collect all checked permissions
        const permissions = [];
        $('.permission-toggle:checked').each(function() {
            const perm = $(this).data('permission');
            if (perm) {
                permissions.push(perm);
            }
        });

        // Disable submit button and show loading state
        disableFormSubmit(true, savePermissionsBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/${clientId}/user/${userId}/permissions`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ permissions: permissions }),
            success: function (response) {
                // Update UI with response (UserRoleMatrix list)
                helpers.updatePermissionsUI(response);
                displayToaster('Success', 'Permissions updated successfully', 'success');
            },
            error: function (xhr) {
                // Extract message from various response formats
                const responseData = xhr.responseJSON || {};
                const message = xhr.responseText || responseData.message || responseData.reason || responseData.error || '';

                if (xhr.status === 400) {
                    if (message.includes('No changes detected')) {
                        displayToaster('No Changes', 'No changes were made to the permissions', 'warning');
                    } else {
                        displayToaster('Error', message || 'Failed to update permissions. Please try again.', 'error');
                    }
                } else if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Error', message || 'Failed to update permissions. Please try again.', 'error');
                }
            },
            complete: function () {
                disableFormSubmit(false, savePermissionsBtn);
            }
        });
    },

    updateUserStatus: (status) => {
        const successNote = status === 'ACTIVE'
            ? 'User has been successfully activated'
            : 'User has been successfully deactivated';

        const request = {
            id: userId,
            status: status
        };

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/${clientId}/user/status`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function () {
                displayToaster('Success', successNote, 'success');
                // Reload page to reflect status change in header badges
                setTimeout(() => location.reload(), 1500);
            },
            error: function (xhr) {
                if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Error', 'Failed to update user status. Please try again.', 'error');
                }
            }
        });
    },

    initiatePasswordReset: () => {
        const request = {
            userId: userId
        };

        $.ajax({
            type: 'POST',
            url: `/api/back-office/client/${clientId}/user/initiatePasswordReset`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function () {
                displayToaster('Success', 'Password reset link has been sent to the user\'s email', 'success');
            },
            error: function (xhr) {
                if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Error', 'Failed to initiate password reset. Please try again.', 'error');
                }
            }
        });
    },

    // ---------------------------------------------------------------------------
    // Profile access (multi-profile links)
    // ---------------------------------------------------------------------------

    profileAccessRowsUrl: () => `/api/back-office/client/${clientId}/user/${userId}/profile-access`,

    loadProfileAccess: () => {
        $.ajax({
            type: 'GET',
            url: events.profileAccessRowsUrl(),
            success: function (response) {
                profileAccessRows = isNullOrUndefined(response) ? [] : response;
                helpers.renderProfileLinks(profileAccessRows);
            },
            error: function (xhr) {
                // 403 = the feature is switched off for this environment. Nothing to
                // manage, so take the whole card (and its menu entry) off the page
                // rather than showing an error the operator can do nothing about.
                if (xhr.status === 403) {
                    toggleElementsVisibility(['profileAccessSection', 'profileAccessNavItem']);
                    return;
                }
                helpers.renderProfileAccessMessage('Could not load profile access. Refresh the page to try again.');
                const message = getSafeErrorMessage(xhr, 'Failed to load profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    loadLinkableProfiles: () => {
        $.ajax({
            type: 'GET',
            url: `${events.profileAccessRowsUrl()}/linkable-profiles`,
            success: function (response) {
                helpers.populateProfileSelect(isNullOrUndefined(response) ? [] : response);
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
            url: `${events.profileAccessRowsUrl()}/duplicates`,
            data: { participantId: participantId },
            success: function (response) {
                helpers.renderDuplicateWarning(response, helpers.selectedProfileName());
            },
            error: function () {
                // A failed duplicate check must not block the grant — the warning is advisory.
                console.error('Duplicate profile check failed for participant ' + participantId);
            }
        });
    },

    grantProfileAccess: () => {
        const ts = helpers.profileSelectInstance();
        const participantId = ts ? ts.getValue() : linkProfileSelect.val();

        if (!participantId) {
            helpers.markProfileSelectInvalid(true);
            displayToaster('Validation error', 'Please choose a profile', 'error');
            return;
        }
        helpers.markProfileSelectInvalid(false);

        disableFormSubmit(true, addLinkSubmitBtn);
        disableFormSubmit(true, addLinkCancelBtn);

        $.ajax({
            type: 'POST',
            url: events.profileAccessRowsUrl(),
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                participantId: participantId,
                permissions: helpers.collectPermissions($('#addLinkPermissions'))
            }),
            success: function () {
                addLinkModal.modal('hide');
                displayToaster('Success', 'Profile access granted', 'success');
                events.loadProfileAccess();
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
            url: `${events.profileAccessRowsUrl()}/${linkId}/permissions`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ permissions: helpers.collectPermissions($('#editLinkPermissions')) }),
            success: function () {
                editLinkModal.modal('hide');
                displayToaster('Success', 'Profile access updated', 'success');
                events.loadProfileAccess();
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
            url: `${events.profileAccessRowsUrl()}/${linkId}/status`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ active: active }),
            success: function () {
                displayToaster('Success', active ? 'Profile access restored' : 'Profile access suspended', 'success');
                events.loadProfileAccess();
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
            url: `${events.profileAccessRowsUrl()}/${linkId}`,
            success: function () {
                displayToaster('Success', 'Profile access removed', 'success');
                events.loadProfileAccess();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to remove profile access. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    deleteUser: () => {
        $.ajax({
            type: 'DELETE',
            url: `/api/back-office/client/${clientId}/user/${userId}/delete`,
            success: function () {
                displayToaster('Success', 'User has been permanently deleted', 'success');
                // Redirect to corporate users list after 1.5 seconds
                setTimeout(() => {
                    window.location.href = `/back-office/clients/corporates/${clientId}/users`;
                }, 1500);
            },
            error: function (xhr) {
                if (xhr.status === 403) {
                    const message = xhr.responseText && xhr.responseText.includes('Cannot delete yourself')
                        ? 'You cannot delete yourself. Please have another administrator perform this action.'
                        : 'You do not have permission to perform this action';
                    displayToaster('Error', message, 'error');
                } else if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else {
                    // Surfaces server guard text (e.g. the approval-level delete guard) verbatim
                    displayToaster('Error', getSafeErrorMessage(xhr, 'Failed to delete user. Please try again.'), 'error');
                }
            }
        });
    }
};

// Helpers object - page-specific utility functions
const helpers = {
    validateForm: (formData) => {
        let isValid = true;

        if (!formData.firstName) {
            showFieldError('firstName', 'First name is required');
            isValid = false;
        }

        if (!formData.lastName) {
            showFieldError('lastName', 'Last name is required');
            isValid = false;
        }

        if (!formData.email) {
            showFieldError('email', 'Email is required');
            isValid = false;
        } else if (!isValidEmail(formData.email)) {
            showFieldError('email', 'Please enter a valid email address');
            isValid = false;
        }

        if (!formData.msisdn) {
            showFieldError('mobileNumber', 'Mobile number is required');
            isValid = false;
        }

        // Username validation
        const usernameRegex = /^[a-zA-Z0-9][a-zA-Z0-9_.]*[a-zA-Z0-9]$/;
        if (!formData.username) {
            showFieldError('username', 'Username is required');
            isValid = false;
        } else if (formData.username.length < 5) {
            showFieldError('username', 'Username must be at least 5 characters');
            isValid = false;
        } else if (formData.username.length > 25) {
            showFieldError('username', 'Username must not exceed 25 characters');
            isValid = false;
        } else if (!usernameRegex.test(formData.username)) {
            showFieldError('username', 'Username must start and end with a letter or number, and can only contain letters, numbers, underscores and dots');
            isValid = false;
        }

        return isValid;
    },

    // Update toggle label text (Enabled/Disabled)
    updateToggleLabel: (toggle, isEnabled) => {
        const label = toggle.siblings('.toggle-label');
        label.text(isEnabled ? 'Enabled' : 'Disabled');
    },

    // Update badge next to toggle (ASSIGNED/NOT ASSIGNED)
    updateBadge: (toggle, isAssigned) => {
        const row = toggle.closest('.list-group-item');
        const badge = row.find('.permission-badge');
        const indicator = badge.find('.legend-indicator');
        const badgeText = badge.find('.badge-text');

        if (isAssigned) {
            badge.removeClass('bg-soft-danger text-danger').addClass('badge bg-soft-success text-success');
            indicator.removeClass('bg-danger').addClass('bg-success');
            badgeText.text('ASSIGNED');
        } else {
            badge.removeClass('bg-soft-success text-success').addClass('badge bg-soft-danger text-danger');
            indicator.removeClass('bg-success').addClass('bg-danger');
            badgeText.text('NOT ASSIGNED');
        }
    },

    // Update permissions UI from server response
    updatePermissionsUI: (roleMatrix) => {
        roleMatrix.forEach(function(role) {
            // scoped — the profile-link modals carry their own data-permission toggles
            const toggle = permissionsForm.find(`[data-permission="${role.permissionSuffix}"]`);
            if (toggle.length) {
                toggle.prop('checked', role.assigned);
                helpers.updateToggleLabel(toggle, role.assigned);
                helpers.updateBadge(toggle, role.assigned);
            }
        });

        // Re-enforce VIEW_TRANSACTIONS rule after update
        setup.initPermissionToggles();
    },

    // ---------------------------------------------------------------------------
    // Profile access (multi-profile links)
    // ---------------------------------------------------------------------------

    // Humanised enum text — replaceAll, so multi-underscore values read cleanly
    humanize: (value) => isNullOrUndefined(value) ? '' : String(value).replaceAll('_', ' '),

    // Ticked permission suffixes inside a matrix. Disabled toggles are still read:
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
    profileSelectInstance: () => linkProfileSelect.length ? linkProfileSelect[0].tomselect : null,

    // Invalid styling must land on the Tom Select wrapper (it inherits form-select) to be visible.
    markProfileSelectInvalid: (invalid) => {
        const ts = helpers.profileSelectInstance();
        const target = ts ? $(ts.wrapper) : linkProfileSelect;
        target.toggleClass('is-invalid', invalid);
    },

    resetAddLinkModal: () => {
        const ts = helpers.profileSelectInstance();
        if (ts) {
            ts.clear(true);   // silent — no change event, so the duplicate check doesn't fire on reset
        }
        helpers.markProfileSelectInvalid(false);
        helpers.applyPermissionsToMatrix($('#addLinkPermissions'), []);
        toggleElementVisibility('duplicateWarning');
    },

    selectedProfileName: () => {
        const ts = helpers.profileSelectInstance();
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
        helpers.applyPermissionsToMatrix($('#editLinkPermissions'), link.permissions);
        editLinkModal.modal('show');
    },

    populateProfileSelect: (profiles) => {
        const ts = helpers.profileSelectInstance();
        if (!ts) {
            return;
        }

        // Rebuild the option set from scratch each open — a stale roster could offer a profile the user
        // has since been linked to. Clear silently so no change event fires mid-rebuild.
        ts.clear(true);
        ts.clearOptions();
        profiles.forEach(function (profile) {
            const type = helpers.humanize(profile.participantType);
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
            helpers.renderProfileAccessMessage('This user can only sign in to their own profile. Grant access to add another.');
            return;
        }

        profileAccessTableBody.empty();
        links.forEach(function (link) {
            profileAccessTableBody.append(helpers.buildProfileAccessRow(link));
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
        profileBody.append($('<small>').addClass('text-muted').text(helpers.humanize(link.participantType)));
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
                    .text(helpers.humanize(permission)));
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

        row.append(helpers.buildProfileAccessActions(link));

        return row;
    },

    // The default profile is the user's OWN membership: it lives on the user record, not on a link, so it
    // cannot be suspended or removed here. A bare "—" left the operator with no idea where to change it —
    // point them at the System Permissions card above, which is the thing that actually governs it.
    buildProfileAccessActions: (link) => {
        const actions = $('<td>');

        if (link.home) {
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
    }
};

// Initialization
$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.onFormSubmit();
    setup.onClickEvents();
    setup.initPermissionToggles();
    setup.initProfileSelect();
    setup.profileAccessEvents();
    events.loadProfileAccess();
});
