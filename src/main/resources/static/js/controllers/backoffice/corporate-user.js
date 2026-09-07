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

// Profile links currently on the page, keyed by link id — the source for the edit modal's ticks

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
            success: function (response) {
                // Deliberately NOT painting the captured values back into the form: while the change
                // waits for a second officer the user's details are still the OLD ones, and a form
                // showing the new ones would be telling the operator something untrue. Reload instead,
                // so the fields always show what the record actually holds.
                displayChangeOutcome(response, 'User details updated successfully');
                reloadPage();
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
                    } else {
                        // The server refusing the change — dual control's "already awaiting approval"
                        // arrives as a plain-text 400 — is a sentence to show, not a retry prompt.
                        displayToaster('Error', getSafeErrorMessage(xhr,
                                'Failed to update user details. Please try again.'), 'error');
                    }
                } else if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Error', getSafeErrorMessage(xhr,
                            'Failed to update user details. Please try again.'), 'error');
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
                // Not repainted from the response for the same reason as the details form above: until
                // a second officer approves, the mandate in force is still the one that was there.
                displayChangeOutcome(response, 'Permissions updated successfully');
                reloadPage();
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
            success: function (response) {
                displayChangeOutcome(response, successNote);
                // Reload page to reflect status change in header badges
                setTimeout(() => location.reload(), 1500);
            },
            error: function (xhr) {
                if (xhr.status === 404) {
                    displayToaster('Error', 'User not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    // A 400 here is the server REFUSING the change (dual control's "already awaiting
                    // approval"), and its one sentence says what to do; "try again" would fail identically.
                    displayToaster('Error', getSafeErrorMessage(xhr,
                            'Failed to update user status. Please try again.'), 'error');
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

    deleteUser: () => {
        $.ajax({
            type: 'DELETE',
            url: `/api/back-office/client/${clientId}/user/${userId}/delete`,
            success: function (response) {
                displayChangeOutcome(response, 'User has been permanently deleted');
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
};

// Initialization. Profile Access lives in profile-access.js (shared with the individual details page)
// and wires itself up on ready.
$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.onFormSubmit();
    setup.onClickEvents();
    setup.initPermissionToggles();
});
