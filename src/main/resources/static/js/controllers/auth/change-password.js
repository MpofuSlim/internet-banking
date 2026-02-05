let changePasswordForm, passwordInput, matchPasswordInput, tokenInput, formSubmitBtn, infoHeading, formInput;

const PASSWORD_PATTERN = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d)(?=.*[\W_])[A-Za-z\d\W_]{8,30}$/;

const setup = {
    bindUI: () => {
        changePasswordForm = $('#changePasswordForm');
        tokenInput = $('#token');
        passwordInput = $('#password');
        matchPasswordInput = $('#confirmPassword');
        formSubmitBtn = $('#formSubmitBtn');
        infoHeading = $('#infoHeading');
        formInput = $('#formInput');
    },
    initializeUtils: () => {
        new HSTogglePassword('.js-toggle-password');
    },
    onFormSubmit: () => {
        changePasswordForm.submit(function (ev) {
            ev.preventDefault();

            // Run validation
            const isValid = validation.validateAll();

            if (isValid) {
                events.changePassword();
            }
        });
    },
    bindInputEvents: () => {
        // Validate on input change for both fields
        passwordInput.on('input', function () {
            validation.validateAll();
        });
        matchPasswordInput.on('input', function () {
            validation.validateAll();
        });
    }
}

const validation = {
    validateAll: () => {
        const password = passwordInput.val();
        const confirmPassword = matchPasswordInput.val();

        let passwordValid = true;
        let confirmValid = true;

        // Validate password meets requirements
        if (!password || !PASSWORD_PATTERN.test(password)) {
            passwordValid = false;
            validation.setInvalid(passwordInput, 'Password does not meet the requirements above.');
        } else {
            validation.setValid(passwordInput);
        }

        // Validate confirm password - only check if it matches (not requirements)
        if (!confirmPassword) {
            confirmValid = false;
            validation.setInvalid(matchPasswordInput, 'Please confirm your password.');
        } else if (password !== confirmPassword) {
            confirmValid = false;
            validation.setInvalid(matchPasswordInput, 'Passwords do not match.');
        } else {
            validation.setValid(matchPasswordInput);
        }

        return passwordValid && confirmValid;
    },

    setInvalid: (input, message) => {
        input.addClass('is-invalid').removeClass('is-valid');
        // input-group is parent, feedback is sibling of input-group
        const inputGroup = input.closest('.input-group');
        inputGroup.addClass('is-invalid').removeClass('is-valid');
        inputGroup.siblings('.invalid-feedback').text(message).addClass('d-block');
    },

    setValid: (input) => {
        input.removeClass('is-invalid').addClass('is-valid');
        const inputGroup = input.closest('.input-group');
        inputGroup.removeClass('is-invalid').addClass('is-valid');
        inputGroup.siblings('.invalid-feedback').removeClass('d-block');
    }
}

const events = {
    changePassword: () => {
        const URL = '/api/auth/change-password';

        let changePasswordRequest = {
            token: tokenInput.val(),
            password: passwordInput.val(),
        }

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: "application/json; charset=utf-8",
            dataType: "json",
            data: JSON.stringify(changePasswordRequest),
            beforeSend: function (msg) {
                disableFormSubmit(true, formSubmitBtn);
            },
            success: function () {
                formInput.remove();
                manageElementClass(infoHeading, 'text-danger');
                manageElementClass(infoHeading, 'text-white', true);
                infoHeading.text("Your password has been successfully updated. Please proceed to log in");
                toggleElementVisibility('infoHeading', true);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr);
                infoHeading.text(message);
                manageElementClass(infoHeading, 'text-white');
                manageElementClass(infoHeading, 'text-danger', true);
                toggleElementVisibility('infoHeading', true);
            }
        });
    },
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.onFormSubmit();
    setup.bindInputEvents();
    setup.initializeUtils();
});
