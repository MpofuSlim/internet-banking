let multiFactorAuthForm;
let authSpinnerText, authInputTextDiv, authInputText;
let actionIdHiddenInput, tokenReferenceHiddenInput;
let twoStepCodeInput1, authCodeInput, rejectionMessageInput;

const setup = {
    bindUI: () => {
        authSpinnerText = $('#authSpinnerText');
        multiFactorAuthForm = $('#multiFactorAuthForm');
        authInputTextDiv = $('#authInputTextDiv');
        authInputText = $('#authInputText');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
        rejectionMessageInput = $('#rejectionMessageInput');
    },
    initializeUtils: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        })
    },
    onFormSubmit: () => {
        multiFactorAuthForm.submit(function (e) {
                if (e.target.checkValidity()) {
                    e.preventDefault();
                    events.authVerification();
                } else {
                    authInputText.text("Enter complete verification code");
                    toggleElementVisibility('authInputTextDiv', true);
                }
            }
        );
    },
    onClickEvents: () => {
        $(document).on('click', '#logoutBtn', function () {
            logout();
        });
    }
}

const events = {
    authVerification: () => {
        let URL = '/api/multi-factor-auth';
        let httpMethod = 'POST';
        const authVerificationRequest = helper.getAuthVerificationRequest();

        if (!isNullOrUndefined(authVerificationRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(authVerificationRequest),
                beforeSend: function (msg) {
                    toggleProperty('multiFactorVerifyBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        window.location.href = '/';
                    } else {
                        resetOtpInputFields();
                        authInputText.text(response.responseDescription);
                        toggleProperty('multiFactorVerifyBtn', 'disabled');
                        toggleElementVisibility('authInputTextDiv', true);
                    }
                },
                error: function (response) {
                    resetOtpInputFields();
                    authInputText.text(response.responseText)
                    toggleProperty('multiFactorVerifyBtn', 'disabled');
                    toggleElementVisibility('authInputTextDiv', true);
                }
            });
        }
    },
}

const helper = {
    getAuthVerificationRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val()
        }
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeUtils();
    setup.onFormSubmit();
    setup.onClickEvents();
    initializeOtpEvents();
});
