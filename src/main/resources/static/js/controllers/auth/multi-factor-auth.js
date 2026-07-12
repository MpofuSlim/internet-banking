let multiFactorAuthForm;
let authSpinnerText, authInputTextDiv, authInputText;
let actionIdHiddenInput, tokenReferenceHiddenInput;
let twoStepCodeInput1, authCodeInput, rejectionMessageInput;
let verificationCodeSpan, deliveryChannelSpan;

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
        verificationCodeSpan = $('#verificationCodeSpan');
        deliveryChannelSpan = $('#deliveryChannelSpan');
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

        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken(false);
        });

        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            events.resendAuthToken(true);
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
                        // Login is only now complete. /auth/resume returns the user to the page they were
                        // bounced from, falling back to the dashboard when there is nothing to resume.
                        window.location.href = '/auth/resume';
                    } else {
                        resetOtpInputFields();
                        authInputText.text(response.responseDescription);
                        toggleProperty('multiFactorVerifyBtn', 'disabled');
                        toggleElementVisibility('authInputTextDiv', true);
                    }
                },
                error: function (xhr) {
                    resetOtpInputFields();
                    const message = getSafeErrorMessage(xhr);
                    authInputText.text(message);
                    toggleProperty('multiFactorVerifyBtn', 'disabled');
                    toggleElementVisibility('authInputTextDiv', true);
                }
            });
        }
    },
    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/multi-factor-auth/resendToken';

        if (useAlternateChannel) {
            URL = '/api/multi-factor-auth/resendToken/alternateChannel';
        }

        let httpMethod = 'POST';
        const resendAuthTokenRequest = helper.getResendAuthTokenRequest();

        if (!isNullOrUndefined(resendAuthTokenRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(resendAuthTokenRequest),
                beforeSend: function (msg) {
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);

                        if (useAlternateChannel) {
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                        }

                    } else {
                        authInputText.text(response.responseDescription);
                        toggleProperty('multiFactorVerifyBtn', 'disabled');
                        toggleElementVisibility('authInputTextDiv', true);
                    }

                    toggleElementsVisibility(['authReferenceDisplayDiv'], true);
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr);
                    authInputText.text(message);
                    toggleProperty('multiFactorVerifyBtn', 'disabled');
                    toggleElementVisibility('authInputTextDiv', true);
                },
                complete: function (response) {
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authInputDisplayDiv'], true);
                    twoStepCodeInput1.focus();
                }
            });
        }
    }
}

const helper = {
    getAuthVerificationRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val()
        }
    },
    getResendAuthTokenRequest: () => {
        return {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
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
