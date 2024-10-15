let changePasswordForm, passwordInput, matchPasswordInput, tokenInput, formSubmitBtn, infoHeading, formInput;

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
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });

        new HSTogglePassword('.js-toggle-password');
    },
    onFormSubmit: () => {
        changePasswordForm.submit(function (ev) {
                ev.preventDefault();

                if (ev.target.checkValidity() && passwordInput.val() === matchPasswordInput.val()) {
                    events.changePassword();
                } else {
                    $('.confirm-password-div').addClass('is-invalid').removeClass('is-valid')
                }
            }
        );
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
            error: function () {
                infoHeading.text("We are unable to process the request at the moment, please try again later");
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
    setup.initializeUtils();
});
