let resetPasswordForm, emailAddressInput, formSubmitBtn;
let formSection, infoSection;

const setup = {
    bindUI: () => {
        resetPasswordForm = $('#initiateResetPasswordForm');
        emailAddressInput = $('#emailAddress');
        formSubmitBtn = $('#formSubmitBtn');
        formSection = $('#formSection');
        infoSection = $('#infoSection');
    },
    onFormSubmit: () => {
        resetPasswordForm.submit(function (e) {
                e.preventDefault();
                events.initiatePasswordReset();
            }
        );
    }
}

const events = {
    initiatePasswordReset: () => {
        const URL = '/api/auth/initiate-password-reset';

        let passwordResetRequest = {
            email: emailAddressInput.val(),
        }

        $.ajax({
            type: 'POST',
            url: URL,
            contentType: "application/json; charset=utf-8",
            dataType: "json",
            data: JSON.stringify(passwordResetRequest),
            beforeSend: function (msg) {
                disableFormSubmit(true, formSubmitBtn);
            },
            success: function () {
                formSection.addClass('d-none');
                infoSection.removeClass('d-none')
                emailAddressInput.val('');
            },
            error: function (response) {
                displayToaster('Request failed', null, 'error');
            }
        });
    },
}

$(document).ready(function () {
    setup.bindUI();
    setup.onFormSubmit();
    initializeCsrf();
});
