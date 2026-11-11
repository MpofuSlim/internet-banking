/**
 * ZIMRA Tax Accounts (client self-registration).
 *
 * Default view: the current registration (TIN, taxpayer, nominated accounts) or an empty state.
 * Wizard, one HSStepForm created once:
 *   Step 1: TIN (prefilled, editable) — a changed TIN is verified with ZIMRA on Continue; an unchanged
 *           one goes straight to the accounts
 *   Step 2: verified taxpayer + account selection (current set pre-selected)
 *   Step 3: summary — added / removed / kept, the old → new TIN warning, "no changes" when nothing moved
 *   Step 4: save → authorization. With 2FA on the OTP is entered here; with it off the approve call
 *           is sent straight away with a null token. The result card is driven by the APPROVE response.
 *
 * Config (from server): registrationConfig.{clientId, tin, taxpayerName, twoFactorAuthEnabled}, accounts[]
 */

let regTinInput, regAccountsSelect, regConfirmSwitch;
let regAuthHeader, regSpinnerText, regAuthCodeInput, verificationCodeSpan, deliveryChannelSpan;
let regAuthorizeBtn, regAbandonBtn, regRetryBtn, regCancelBtn;
let actionIdHiddenInput, requestIdHiddenInput, tokenReferenceHiddenInput;
let twoStepCodeInput1;

let stepForm = null;
let verifiedTin = null;
let verifiedTaxpayerName = null;
let reviewHasChanges = false;

const setup = {
    bindUI: () => {
        regTinInput = $('#regTinInput');
        regConfirmSwitch = $('#regConfirmSwitch');
        regAuthHeader = $('#regAuthHeader');
        regSpinnerText = $('#regSpinnerText');
        regAuthCodeInput = $('#authCodeInput');
        verificationCodeSpan = $('#verificationCodeSpan');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        regAuthorizeBtn = $('#regAuthorizeBtn');
        regAbandonBtn = $('#regAbandonBtn');
        regRetryBtn = $('#regRetryBtn');
        regCancelBtn = $('#regCancelBtn');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        requestIdHiddenInput = $('#requestIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
    },

    attachListeners: () => {
        $('.start-registration-btn').on('click', events.showWizard);
        regCancelBtn.on('click', events.hideWizard);
        regAuthorizeBtn.on('click', events.approve);
        regAbandonBtn.on('click', events.abandon);
        regRetryBtn.on('click', events.backToReview);
        $('.resentTokenBtn').on('click', function () { events.resendAuthToken(false); });
        $('.resentTokenAlternateChannelBtn').on('click', function () { events.resendAuthToken(true); });
    },

    initializeComponents: () => {
        if (!$('#registrationForm').length) return;

        HSBsDropdown.init();

        regAccountsSelect = new TomSelect('#regAccountsSelect', {
            placeholder: 'Select the accounts that may pay tax...',
            plugins: ['remove_button']
        });

        // Created ONCE, and wrapped so a jump back through the stepper also runs onPrevStep (helper.js).
        stepForm = new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: events.save,
            onNextStep: function () {
                if (helper.activeStep() === 'regAccountsStep') {
                    events.verifyTin();
                } else if (helper.activeStep() === 'regReviewStep') {
                    helper.populateReview();
                }
                helper.scrollToTop();
            },
            onPrevStep: function () {
                // Anything accepted on a later step is reset: a review confirmed for one selection must
                // not survive an edit to it.
                regConfirmSwitch.prop('checked', false);
                toggleElementsVisibility(['regTinChangeAlert', 'regNoChangesAlert', 'regNoAccountsAlert']);
                helper.scrollToTop();
            }
        }));
    }
};

const events = {
    showWizard: () => {
        verifiedTin = null;
        verifiedTaxpayerName = null;
        regTinInput.val(registrationConfig.tin || '');
        if (regAccountsSelect) {
            regAccountsSelect.setValue(helper.registeredIds(), true);
        }
        regConfirmSwitch.prop('checked', false);
        helper.resetStep2();
        helper.resetConfirmStep();
        toggleElementVisibility('defaultView');
        toggleElementVisibility('registrationView', true);
        helper.scrollToTop();
    },

    hideWizard: () => {
        toggleElementVisibility('registrationView');
        toggleElementVisibility('defaultView', true);
    },

    verifyTin: () => {
        var tin = regTinInput.val().trim();
        helper.resetStep2();

        // The registered TIN was verified when it was registered; only a changed one is asked again.
        if (registrationConfig.tin && tin === registrationConfig.tin.trim()) {
            helper.showVerified(tin, registrationConfig.taxpayerName);
            return;
        }

        $.ajax({
            type: 'POST',
            url: '/api/client/zimra/verify-tin',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ tin: tin }),
            success: function (response) {
                if (response.verified) {
                    helper.showVerified(tin, response.taxpayerName);
                } else {
                    helper.showVerifyError(tin, response.responseDescription || 'ZIMRA did not recognise this TIN');
                }
            },
            error: function (xhr) {
                helper.showVerifyError(tin, getSafeErrorMessage(xhr, 'The TIN could not be verified. Please try again.'));
            }
        });
    },

    save: () => {
        if (!reviewHasChanges) {
            return;
        }

        // finish() never navigates, so the confirmation step is reached the way a recovery button
        // does it: through the stepper's own link (the wrapper reads the direction from it).
        helper.resetConfirmStep();
        regAuthHeader.text('Processing Request');
        regSpinnerText.text('');
        toggleElementVisibility('regProcessingDisplayDiv', true);
        helper.goToStep('regConfirmStep');
        helper.scrollToTop();

        $.ajax({
            type: 'POST',
            url: '/api/client/zimra/registration',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                tin: verifiedTin,
                accountIds: regAccountsSelect.getValue()
            }),
            success: function (response) {
                if (!isSuccessfulResponse(response)) {
                    helper.showResult(false, response.responseDescription || 'The registration could not be saved.');
                    return;
                }

                actionIdHiddenInput.val(response.actionId);
                requestIdHiddenInput.val(response.resourceId);
                tokenReferenceHiddenInput.val(response.reference);

                if (response.twoFactorAuthEnabled) {
                    // The code was sent; ask for it. Nothing is applied until it is confirmed.
                    regAuthHeader.text('2-Step Registration Authorization');
                    verificationCodeSpan.text(response.reference);
                    deliveryChannelSpan.text(response.deliveryChannel);
                    $('.resentTokenBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                    $('.resentTokenAlternateChannelBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                    toggleElementVisibility('regProcessingDisplayDiv');
                    toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv'], true);
                    toggleElementsVisibility(['regConfirmFooter', 'regAbandonBtn', 'regAuthorizeDiv'], true);
                    twoStepCodeInput1.focus();
                } else {
                    // No code was ever sent, so never ask for one: complete straight away.
                    regSpinnerText.text('Confirming with ZIMRA...');
                    events.approve();
                }
            },
            error: function (xhr) {
                helper.showResult(false, getSafeErrorMessage(xhr, 'The registration could not be saved. Please try again.'));
            }
        });
    },

    approve: () => {
        var token = null;
        if (isElementVisible('regAuthInputDisplayDiv')) {
            token = regAuthCodeInput.val();
            if (!token || token.trim().length < 6) {
                regSpinnerText.text('Enter the complete verification code');
                manageElementClass(regSpinnerText, 'text-primary');
                manageElementClass(regSpinnerText, 'text-danger', true);
                toggleElementVisibility('regProcessingDisplayDiv', true);
                toggleElementVisibility('regSpinnerDiv');
                return;
            }
        }

        disableFormSubmit(true, regAuthorizeBtn);
        disableFormSubmit(true, regAbandonBtn);
        toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv', 'regConfirmFooter']);
        manageElementClass(regSpinnerText, 'text-danger');
        manageElementClass(regSpinnerText, 'text-primary', true);
        regSpinnerText.text('Confirming with ZIMRA...');
        toggleElementVisibility('regSpinnerDiv', true);
        toggleElementVisibility('regProcessingDisplayDiv', true);

        $.ajax({
            type: 'POST',
            url: '/api/client/zimra/registration/approve',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: actionIdHiddenInput.val(),
                reference: tokenReferenceHiddenInput.val(),
                token: token,
                status: 'APPROVED'
            }),
            success: function (response) {
                if (response.status === 'COMPLETED') {
                    helper.showResult(true, 'Accounts registered. Before you can pay tax through InnBucks, sign in to the ZIMRA portal (website) and select InnBucks as the bank for your tax payments.');
                    displayToaster('Registration saved', 'Before you can pay, select InnBucks as your tax bank on the ZIMRA portal (website).', 'success');
                    reloadPage();
                } else {
                    // ZIMRA gave no answer: it may have taken the change, so the heading must not say it did not.
                    helper.showResult(false, response.responseDescription || 'ZIMRA did not accept the registration.',
                        response.outcomeUnknown === true);
                }
            },
            error: function (xhr) {
                var message = getSafeErrorMessage(xhr, 'The registration could not be confirmed. Please try again.');
                if (token) {
                    // A wrong code: clear the boxes and stay on the step so the user can try again.
                    $('.code-input').val('');
                    regAuthCodeInput.val('');
                    regSpinnerText.text(message);
                    manageElementClass(regSpinnerText, 'text-primary');
                    manageElementClass(regSpinnerText, 'text-danger', true);
                    toggleElementVisibility('regSpinnerDiv');
                    toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv', 'regConfirmFooter'], true);
                    twoStepCodeInput1.focus();
                } else {
                    helper.showResult(false, message);
                }
            },
            complete: function () {
                disableFormSubmit(false, regAuthorizeBtn);
                disableFormSubmit(false, regAbandonBtn);
            }
        });
    },

    abandon: () => {
        var requestId = requestIdHiddenInput.val();
        if (!requestId) {
            events.hideWizard();
            return;
        }
        disableFormSubmit(true, regAbandonBtn);
        disableFormSubmit(true, regAuthorizeBtn);

        $.ajax({
            type: 'POST',
            url: '/api/client/zimra/registration/' + requestId + '/cancel',
            success: function () {
                displayToaster('Request cancelled', 'The registration was not saved', 'success');
                reloadPage();
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'The request could not be cancelled'), 'error');
            },
            complete: function () {
                disableFormSubmit(false, regAbandonBtn);
                disableFormSubmit(false, regAuthorizeBtn);
            }
        });
    },

    backToReview: () => {
        // A failed save leaves nothing in flight; the review step is still valid to edit or resend.
        helper.resetConfirmStep();
        regConfirmSwitch.prop('checked', false);
        helper.goToStep('regReviewStep');
    },

    resendAuthToken: (useAlternateChannel) => {
        var url = useAlternateChannel
            ? '/api/client/zimra/registration/resendToken/alternateChannel'
            : '/api/client/zimra/registration/resendToken';

        $.ajax({
            type: 'POST',
            url: url,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: actionIdHiddenInput.val(),
                reference: tokenReferenceHiddenInput.val()
            }),
            beforeSend: function () {
                $('.code-input').val('');
                regAuthCodeInput.val('');
                regSpinnerText.text('');
                toggleElementVisibility('regProcessingDisplayDiv', true);
                toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv', 'regConfirmFooter']);
            },
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    verificationCodeSpan.text(response.reference);
                    deliveryChannelSpan.text(response.deliveryChannel);
                    actionIdHiddenInput.val(response.actionId);
                    tokenReferenceHiddenInput.val(response.reference);
                    displayToaster('Request processed', response.responseDescription, 'success');

                    if (useAlternateChannel) {
                        $('.resentTokenBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'email' : 'sms'));
                        $('.resentTokenAlternateChannelBtn').text('Resend a new code on ' + (response.deliveryChannel === 'email' ? 'sms' : 'email'));
                    }
                } else {
                    displayToaster('Request failed', response.responseDescription, 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to resend the code. Please try again.'), 'error');
            },
            complete: function () {
                toggleElementVisibility('regProcessingDisplayDiv');
                toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv', 'regConfirmFooter'], true);
                twoStepCodeInput1.focus();
            }
        });
    }
};

const helper = {
    activeStep: () => {
        var active = document.querySelector('#regStepFormContent > .active');
        return active ? active.id : '';
    },

    /** The progress bar is static for the user, but its links still drive the plugin programmatically. */
    goToStep: (stepId) => {
        var link = document.querySelector('#regStepFormProgress a[data-hs-step-form-next-options*="' + stepId + '"]');
        if (link) link.click();
    },

    registeredIds: () => accounts.filter(function (a) { return a.zimraTaxAccount; }).map(function (a) { return a.id; }),

    accountLabel: (id) => {
        var account = accounts.find(function (a) { return a.id === id; });
        return account ? account.mask + ' - ' + account.currency : id;
    },

    resetStep2: () => {
        verifiedTin = null;
        verifiedTaxpayerName = null;
        toggleElementVisibility('regVerifyProcessingDiv', true);
        toggleElementsVisibility(['regVerifyErrorDiv', 'regAccountsDiv', 'regAccountsFooter', 'regAccountsContinueDiv']);
    },

    showVerified: (tin, taxpayerName) => {
        verifiedTin = tin;
        verifiedTaxpayerName = taxpayerName || '';
        $('#regVerifiedTin').text(tin);
        $('#regVerifiedName').text(verifiedTaxpayerName || '- - -');
        toggleElementVisibility('regVerifyProcessingDiv');
        toggleElementsVisibility(['regAccountsDiv', 'regAccountsFooter', 'regAccountsContinueDiv'], true);
    },

    showVerifyError: (tin, message) => {
        $('#regVerifyErrorTin').text(tin);
        $('#regVerifyErrorTimestamp').text(moment().format("DD MMM YYYY HH:mm"));
        $('#regVerifyErrorMessage').text(message);
        toggleElementVisibility('regVerifyProcessingDiv');
        toggleElementsVisibility(['regVerifyErrorDiv', 'regAccountsFooter'], true);
    },

    populateReview: () => {
        var selected = regAccountsSelect.getValue();
        var registered = helper.registeredIds();
        var added = selected.filter(function (id) { return registered.indexOf(id) < 0; });
        var removed = registered.filter(function (id) { return selected.indexOf(id) < 0; });
        var kept = selected.filter(function (id) { return registered.indexOf(id) >= 0; });
        var currentTin = registrationConfig.tin ? registrationConfig.tin.trim() : null;
        var tinChanged = verifiedTin !== currentTin;

        $('#regReviewTin').text(verifiedTin);
        $('#regReviewName').text(verifiedTaxpayerName || '- - -');
        $('#regReviewOldTin').text(currentTin || '');
        $('#regReviewNewTin').text(verifiedTin);
        toggleElementVisibility('regTinChangeAlert', tinChanged && !!currentTin);

        helper.fillAccountRow('regReviewAddedRow', 'regReviewAdded', added);
        helper.fillAccountRow('regReviewRemovedRow', 'regReviewRemoved', removed);
        helper.fillAccountRow('regReviewKeptRow', 'regReviewKept', kept);

        // Removing every account would be deregistering, which this page does not do; nothing to save
        // either when the set and the TIN both stand as they are.
        var noAccounts = selected.length === 0;
        reviewHasChanges = !noAccounts && (tinChanged || added.length > 0 || removed.length > 0);
        toggleElementVisibility('regNoAccountsAlert', noAccounts);
        toggleElementVisibility('regNoChangesAlert', !noAccounts && !reviewHasChanges);
        toggleElementVisibility('regConfirmSwitchDiv', reviewHasChanges);
        toggleElementVisibility('regSaveBtn', reviewHasChanges);
    },

    fillAccountRow: (rowId, valueId, ids) => {
        // Masks and currencies are the server's own values, but they are still interpolated into HTML.
        // One block per account: each reads as its own line, on a phone and to a screen reader alike.
        var html = ids.map(function (id) {
            return '<span class="d-block">' + escapeHtml(helper.accountLabel(id)) + '</span>';
        }).join('');
        $('#' + valueId).html(html);
        toggleElementVisibility(rowId, ids.length > 0);
    },

    resetConfirmStep: () => {
        toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv', 'regConfirmFooter',
            'regAbandonBtn', 'regRetryBtn', 'regDoneBtn', 'regAuthorizeDiv', 'regSuccessImageDiv', 'regErrorImageDiv']);
        toggleElementsVisibility(['regAuthImageDiv', 'regProcessingDisplayDiv', 'regSpinnerDiv'], true);
        manageElementClass(regSpinnerText, 'text-danger');
        manageElementClass(regSpinnerText, 'text-primary', true);
        regSpinnerText.text('');
        $('#regResultText').text('');
        $('.code-input').val('');
        regAuthCodeInput.val('');
        actionIdHiddenInput.val('');
        requestIdHiddenInput.val('');
        tokenReferenceHiddenInput.val('');
    },

    showResult: (success, message, outcomeUnknown) => {
        toggleElementsVisibility(['regReferenceDisplayDiv', 'regAuthInputDisplayDiv', 'regAuthImageDiv',
            'regAbandonBtn', 'regAuthorizeDiv', 'regSpinnerDiv']);
        toggleElementVisibility('regProcessingDisplayDiv', true);
        regAuthHeader.text(success ? 'Registration saved'
            : outcomeUnknown ? 'Registration not confirmed' : 'Registration not saved');
        // The heading says what happened; the sentence under it is read, so it is set at reading size.
        regSpinnerText.text('');
        var resultText = $('#regResultText');
        resultText.text(message);
        manageElementClass(resultText, 'text-danger', !success);
        toggleElementVisibility(success ? 'regSuccessImageDiv' : 'regErrorImageDiv', true);
        if (!success) {
            toggleElementsVisibility(['regConfirmFooter', 'regRetryBtn', 'regDoneBtn'], true);
        }
    },

    scrollToTop: () => {
        window.scrollTo({ top: 0, behavior: 'smooth' });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.attachListeners();
    if ($('#registrationForm').length) {
        // Shared OTP handling: fills all six boxes from an SMS autofill/paste and keeps the hidden
        // #authCodeInput in sync (standard fragment ids).
        initializeOtpEvents('#otp-input', '#authCodeInput', 'regSpinnerText');
    }
    setup.initializeComponents();
});
