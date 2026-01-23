/**
 * User Profile Page Controller
 * Handles all user profile page functionality including password change.
 */

let changePasswordForm, currentPasswordInput, newPasswordInput, confirmPasswordInput, formSubmitBtn;

const setup = {
    bindUI: () => {
        // Password change form elements
        changePasswordForm = $('#changePasswordForm');
        currentPasswordInput = $('#currentPassword');
        newPasswordInput = $('#newPassword');
        confirmPasswordInput = $('#confirmPassword');
        formSubmitBtn = $('#changePasswordBtn');
    },

    initializeUtils: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });
    },

    initializePasswordChange: () => {
        if (changePasswordForm.length === 0) return;

        // Form submission handler
        changePasswordForm.submit(function (ev) {
            ev.preventDefault();

            if (ev.target.checkValidity() && newPasswordInput.val() === confirmPasswordInput.val()) {
                events.changePassword();
            } else {
                $('.confirm-password-div').addClass('is-invalid').removeClass('is-valid');
            }
        });

        // Password match validation on input
        confirmPasswordInput.on('input', function () {
            if (newPasswordInput.val() !== confirmPasswordInput.val()) {
                $('.confirm-password-div').addClass('is-invalid').removeClass('is-valid');
            } else {
                $('.confirm-password-div').addClass('is-valid').removeClass('is-invalid');
            }
        });

        // Re-validate confirm password when new password changes
        newPasswordInput.on('input', function () {
            // Only validate if confirm password has a value
            if (confirmPasswordInput.val()) {
                if (newPasswordInput.val() !== confirmPasswordInput.val()) {
                    $('.confirm-password-div').addClass('is-invalid').removeClass('is-valid');
                } else {
                    $('.confirm-password-div').addClass('is-valid').removeClass('is-invalid');
                }
            }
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
            },
            error: function (xhr) {
                const message = xhr.responseText || 'An error occurred. Please try again.';

                if (xhr.status === 400) {
                    displayToaster('Request Failed', message, 'error');
                } else if (xhr.status === 401) {
                    displayToaster('Session Expired', 'Please log in again.', 'error');
                    setTimeout(function () {
                        window.location.href = '/auth/login';
                    }, 2000);
                } else {
                    displayToaster('Request Failed', message, 'error');
                }
            },
            complete: function () {
                disableFormSubmit(false, formSubmitBtn);
                changePasswordForm[0].reset();
                $('.confirm-password-div').removeClass('is-invalid is-valid');
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializePasswordChange();
    setup.initializeUtils();
});
