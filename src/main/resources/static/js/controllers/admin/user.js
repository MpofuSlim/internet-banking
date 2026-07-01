/**
 * Admin User Detail Page - Update User Details Handler
 * Handles AJAX form submission for updating back office user information.
 */

// DOM element references
let userDetailsForm, saveBasicInfoBtn;
let userRolesForm, saveRolesBtn, userRolesSelect;
let firstNameInput, lastNameInput, emailInput, mobileNumberInput;

// Field mapping: DTO field names to HTML element IDs
const fieldMap = {
    'firstName': 'firstName',
    'lastName': 'lastName',
    'email': 'email',
    'msisdn': 'mobileNumber'
};

// Setup object - initialization
const setup = {
    bindUI: () => {
        userDetailsForm = $('#userDetailsForm');
        saveBasicInfoBtn = $('#saveBasicInfoBtn');
        userRolesForm = $('#userRolesForm');
        saveRolesBtn = $('#saveRolesBtn');
        userRolesSelect = $('#userRoles');
        firstNameInput = $('#firstName');
        lastNameInput = $('#lastName');
        emailInput = $('#email');
        mobileNumberInput = $('#mobileNumber');
    },

    // Rich department picker (back office users only). Each <option> carries its description in
    // data-description; render shows it under the name. The underlying <select> still backs
    // $('#department').val(), so the save payload is unchanged.
    initDepartmentSelect: () => {
        const el = document.querySelector('#department');
        if (!el || typeof TomSelect === 'undefined') {
            return; // client users have no department field; guard if the lib is absent
        }
        // Capture the server-selected department BEFORE init — with allowEmptyOption TomSelect
        // otherwise defaults to the empty "No department" option and drops the current value.
        const preselected = el.value;
        const ts = new TomSelect(el, {
            allowEmptyOption: true,
            render: {
                option: (data, escape) => {
                    const opt = el.querySelector('option[value="' + data.value + '"]');
                    const desc = opt && opt.dataset.description
                        ? '<div class="text-muted small">' + escape(opt.dataset.description) + '</div>' : '';
                    return '<div class="py-1"><div>' + escape(data.text) + '</div>' + desc + '</div>';
                },
                item: (data, escape) => '<div>' + escape(data.text) + '</div>'
            }
        });
        ts.setValue(preselected || '', true); // silent — restore the user's current department
    },

    onFormSubmit: () => {
        userDetailsForm.on('submit', function (e) {
            e.preventDefault();
            events.updateUserDetails();
        });

        userRolesForm.on('submit', function (e) {
            e.preventDefault();
            events.updateUserRoles();
        });
    },

    onClickEvents: () => {
        $(document).on('click', '.initiatePasswordReset', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.initiatePasswordReset(itemId),
                'Reset password',
                'Send this user a password reset link? Their current password keeps working until they complete the reset.');
        });

        $(document).on('click', '.activateUser', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.updateUserStatus(itemId, 'ACTIVE'),
                'Activate user',
                'They will be able to sign in again. Continue?');
        });

        $(document).on('click', '.deactivateUser', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.updateUserStatus(itemId, 'INACTIVE'),
                'Deactivate user',
                'They will be signed out and blocked from signing in until you reactivate them. Continue?');
        });

        $(document).on('click', '.unlockUser', function () {
            const itemId = $(this).attr('data-item-id');
            confirmationPrompt(
                () => events.updateUserStatus(itemId, 'ACTIVE'),
                'Unlock user',
                'This clears the account lock so they can sign in again. Continue?');
        });
    }
};

// Events object - AJAX calls and user interactions
const events = {
    updateUserDetails: () => {
        // Clear previous validation errors
        clearValidationErrors();

        // Get form data. Username is immutable on this page, so it is intentionally omitted —
        // the server leaves it unchanged when absent. department is present only for back office
        // users (empty string = no department).
        const formData = {
            firstName: firstNameInput.val().trim(),
            lastName: lastNameInput.val().trim(),
            email: emailInput.val().trim(),
            msisdn: mobileNumberInput.val().trim(),
            groupId: $('#department').val() || null
        };

        // Client-side validation
        if (!helpers.validateForm(formData)) {
            return;
        }

        // Disable submit button and show loading state
        disableFormSubmit(true, saveBasicInfoBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/admin/user/${userId}/details`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function (response, textStatus, xhr) {
                if (xhr.status === 304) {
                    // No changes detected
                    displayToaster('No Changes', 'No changes were made to the user details', 'warning');
                    return;
                }

                // Update form with response (especially standardized msisdn)
                firstNameInput.val(response.firstName);
                lastNameInput.val(response.lastName);
                emailInput.val(response.email);
                mobileNumberInput.val(response.msisdn);

                displayToaster('Success', 'User details updated successfully', 'success');
            },
            error: function (xhr) {
                if (xhr.status === 304) {
                    // No changes detected - jQuery may treat 304 as error in some cases
                    displayToaster('No Changes', 'No changes were made to the user details', 'warning');
                } else if (xhr.status === 400 && xhr.responseJSON) {
                    // Handle validation errors from server
                    displayServerValidationErrors(xhr.responseJSON, fieldMap);
                    displayToaster('Validation Error', 'Please correct the highlighted fields', 'error');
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

    updateUserRoles: () => {
        const roleIds = userRolesSelect.val();

        if (isNullOrUndefined(roleIds) || roleIds.length === 0) {
            displayToaster('Validation Error', 'Select at least one role', 'error');
            return;
        }

        disableFormSubmit(true, saveRolesBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/admin/user/${userId}/roles`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({roleIds: roleIds}),
            success: function () {
                displayToaster('Success',
                    'Roles updated — changes apply at next sign in', 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update roles. Please try again.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, saveRolesBtn);
            }
        });
    },

    initiatePasswordReset: (itemId) => {
        const successNote = 'Password reset link sent to user by email';
        let URL = `/api/admin/user/${itemId}/initiatePasswordReset`;
        let httpMethod = 'POST';

        $.ajax({
            type: httpMethod,
            url: URL,
            contentType: 'application/json; charset=utf-8',
            success: function (response) {
                displayToaster('Request processed', successNote, 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to send password reset. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    updateUserStatus: (itemId, status) => {
        const successNote = status === 'ACTIVE' ? 'User has been successfully activated'
            : 'User has been successfully deactivated';
        let URL = `/api/admin/user/${itemId}/status`;
        let httpMethod = 'PUT';
        const request = {
            userId: itemId,
            status
        };

        $.ajax({
            type: httpMethod,
            url: URL,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(request),
            success: function (response) {
                displayToaster('Request processed', successNote, 'success');
                // Reload page to reflect status changes
                setTimeout(function () {
                    location.reload();
                }, 1500);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update user status. Please try again.');
                displayToaster('Request failed', message, 'error');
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

        return isValid;
    }
};

// Initialization
$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initDepartmentSelect();
    setup.onFormSubmit();
    setup.onClickEvents();
});
