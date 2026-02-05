/**
 * User Profile Page Controller
 * Handles all user profile page functionality including password change.
 */

let changePasswordForm, currentPasswordInput, newPasswordInput, confirmPasswordInput, formSubmitBtn;

const PASSWORD_PATTERN = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[\W_])[A-Za-z\d\W_]{8,30}$/;

const setup = {
    bindUI: () => {
        // Password change form elements
        changePasswordForm = $('#changePasswordForm');
        currentPasswordInput = $('#currentPassword');
        newPasswordInput = $('#newPassword');
        confirmPasswordInput = $('#confirmPassword');
        formSubmitBtn = $('#changePasswordBtn');
    },

    initializePasswordChange: () => {
        if (changePasswordForm.length === 0) return;

        // Form submission handler
        changePasswordForm.submit(function (ev) {
            ev.preventDefault();

            const isValid = validation.validateAll();

            if (isValid) {
                events.changePassword();
            }
        });

        // Validate on input change
        currentPasswordInput.on('input', function () {
            validation.validateCurrentPassword();
        });

        newPasswordInput.on('input', function () {
            validation.validateNewPassword();
            // Re-validate confirm if it has a value
            if (confirmPasswordInput.val()) {
                validation.validateConfirmPassword();
            }
        });

        confirmPasswordInput.on('input', function () {
            validation.validateConfirmPassword();
        });
    }
};

const validation = {
    validateAll: () => {
        const currentValid = validation.validateCurrentPassword();
        const newValid = validation.validateNewPassword();
        const confirmValid = validation.validateConfirmPassword();

        return currentValid && newValid && confirmValid;
    },

    validateCurrentPassword: () => {
        const currentPassword = currentPasswordInput.val();

        if (!currentPassword) {
            validation.setInvalid(currentPasswordInput, 'Please enter your current password.');
            return false;
        }

        validation.setValid(currentPasswordInput);
        return true;
    },

    validateNewPassword: () => {
        const newPassword = newPasswordInput.val();

        if (!newPassword || !PASSWORD_PATTERN.test(newPassword)) {
            validation.setInvalid(newPasswordInput, 'Password does not meet the requirements below.');
            return false;
        }

        validation.setValid(newPasswordInput);
        return true;
    },

    validateConfirmPassword: () => {
        const newPassword = newPasswordInput.val();
        const confirmPassword = confirmPasswordInput.val();

        if (!confirmPassword) {
            validation.setInvalid(confirmPasswordInput, 'Please confirm your password.');
            return false;
        }

        if (newPassword !== confirmPassword) {
            validation.setInvalid(confirmPasswordInput, 'Passwords do not match.');
            return false;
        }

        validation.setValid(confirmPasswordInput);
        return true;
    },

    setInvalid: (input, message) => {
        input.addClass('is-invalid').removeClass('is-valid');
        const inputGroup = input.closest('.input-group');
        inputGroup.addClass('is-invalid').removeClass('is-valid');
        inputGroup.siblings('.invalid-feedback').text(message).addClass('d-block');
    },

    setValid: (input) => {
        input.removeClass('is-invalid').addClass('is-valid');
        const inputGroup = input.closest('.input-group');
        inputGroup.removeClass('is-invalid').addClass('is-valid');
        inputGroup.siblings('.invalid-feedback').removeClass('d-block');
    },

    clearAll: () => {
        [currentPasswordInput, newPasswordInput, confirmPasswordInput].forEach(input => {
            input.removeClass('is-invalid is-valid');
            const inputGroup = input.closest('.input-group');
            inputGroup.removeClass('is-invalid is-valid');
            inputGroup.siblings('.invalid-feedback').removeClass('d-block');
        });
    }
};

const events = {
    changePassword: () => {
        const URL = '/api/user/change-password';

        let changePasswordRequest = {
            currentPassword: currentPasswordInput.val(),
            newPassword: newPasswordInput.val(),
            confirmPassword: confirmPasswordInput.val()
        };

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: "application/json; charset=utf-8",
            dataType: "json",
            data: JSON.stringify(changePasswordRequest),
            beforeSend: function () {
                disableFormSubmit(true, formSubmitBtn);
            },
            success: function (response) {
                displayToaster('Password Changed', response.message, 'success');
                changePasswordForm[0].reset();
                validation.clearAll();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Password change failed. Please try again.');
                displayToaster('Request Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, formSubmitBtn);
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializePasswordChange();
});
