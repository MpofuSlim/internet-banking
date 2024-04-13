let changePasswordForm, passwordInput, matchPasswordInput, tokenInput, formSubmitBtn, alertPasswordContainer, infoSection;

const setup = {
    bindUI: () => {
        changePasswordForm = $('#changePasswordForm');
        tokenInput = $('#token');
        passwordInput = $('#password');
        matchPasswordInput = $('#confirmPassword');
        formSubmitBtn = $('#formSubmitBtn');
        infoSection = $('#infoSection');
        alertPasswordContainer = $('#alertPasswordContainer');
    },
    initializeUtils: () => {
        new HSTogglePassword('.js-toggle-password');

        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });
    },
    onFormSubmit: () => {
        changePasswordForm.submit(function (ev) {
                if (ev.target.checkValidity()) {
                    ev.preventDefault();
                    events.changePassword();
                }
            }
        );
    }
}

const events = {
    changePassword: () => {
        const successNote = 'Your password was successfully changed, please continue to login';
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
                changePasswordForm.addClass('d-none');
                infoSection.removeClass('d-none');
                tokenInput.val('');
                passwordInput.val('');
                matchPasswordInput.val('');
            },
            error: function (response) {
                console.log("Error processing request: " + response)
                displayToaster('Request failed', null, 'error');
            }
        });
    },
}

$(document).ready(function () {
    setup.bindUI();
    setup.onFormSubmit();
    setup.initializeUtils();
});
