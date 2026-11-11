/**
 * ZIMRA Tax Accounts, back office (registering the bank's own TIN and tax accounts).
 *
 * Modelled on client/zimra-registration.js: same wizard, same OTP branching, same result card. ONE step
 * differs: the bank has no linked accounts to pick from, so the accounts step is "enter a number, see
 * what core banking says about it, add it". The server inquires every number again on save; nothing
 * shown here is trusted there except the number and the branch chosen for it.
 *
 * Config (from server): registrationConfig.{tin, taxpayerName, twoFactorAuthEnabled},
 * registeredAccounts[] (the current nomination), openPayments[] (tax payments not yet settled).
 */

let regTinInput, regConfirmSwitch, regAccountNumberInput, regBranchToggle, regBranchSelect;
// The nomination being built: [{accountNumber, branchCode, holderName, currency, branchName}].
let selectedAccounts = [];
// The account core banking just described, awaiting "Add this account".
let lookedUpAccount = null;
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
        regAccountNumberInput = $('#regAccountNumberInput');
        regBranchToggle = $('#regBranchToggle');
        regBranchSelect = $('#regBranchSelect');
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
        $('#regLookupBtn').on('click', events.lookupAccount);
        $('#regAddAccountBtn').on('click', events.addLookedUpAccount);
        $('#regDiscardLookupBtn').on('click', helper.resetLookup);
        $('#regAccountsList').on('click', '.remove-account-btn', function () {
            events.removeAccount(String($(this).data('account')));
        });
        regBranchToggle.on('change', function () {
            helper.toggleBranchElement('regBranchSelectDiv', regBranchToggle.is(':checked'));
        });
        // Enter in the number box looks the account up; it must not submit the wizard.
        regAccountNumberInput.on('keydown', function (e) {
            if (e.key === 'Enter') {
                e.preventDefault();
                events.lookupAccount();
            }
        });
    },

    initializeComponents: () => {
        if (!$('#registrationForm').length) return;

        HSBsDropdown.init();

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
                toggleElementsVisibility(['regTinChangeAlert', 'regNoChangesAlert', 'regNoAccountsAlert', 'regOpenPaymentsAlert']);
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
        selectedAccounts = helper.registeredSet();
        helper.renderAccounts();
        helper.resetLookup();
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
            url: '/api/back-office/zimra/registration/verify-tin',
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
            url: '/api/back-office/zimra/registration',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                tin: verifiedTin,
                accounts: selectedAccounts.map(function (a) {
                    return { accountNumber: a.accountNumber, branchCode: a.branchCode || null };
                })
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
            url: '/api/back-office/zimra/registration/approve',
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
            url: '/api/back-office/zimra/registration/' + requestId + '/cancel',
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

    lookupAccount: () => {
        var number = (regAccountNumberInput.val() || '').replace(/\s+/g, '');
        helper.resetLookup(true);
        if (!number) {
            helper.showLookupError('Enter an account number to look up.');
            return;
        }
        if (selectedAccounts.some(function (a) { return a.accountNumber === number; })) {
            helper.showLookupError('This account is already in the list.');
            return;
        }

        var lookupBtn = $('#regLookupBtn');
        disableFormSubmit(true, lookupBtn);
        $.ajax({
            type: 'GET',
            url: '/api/back-office/accounts/' + encodeURIComponent(number) + '/details',
            success: function (response) {
                if (!isSuccessfulResponse(response)) {
                    helper.showLookupError('We could not find this account. Check the number and try again.');
                    return;
                }
                if (String(response.type || '').toUpperCase() === 'WALLET') {
                    helper.showLookupError('This is a wallet. Only bank accounts can pay ZIMRA tax.');
                    return;
                }
                helper.showLookupResult(number, response);
            },
            error: function (xhr) {
                helper.showLookupError(getSafeErrorMessage(xhr, 'The account could not be looked up. Please try again.'));
            },
            complete: function () {
                disableFormSubmit(false, lookupBtn);
            }
        });
    },

    addLookedUpAccount: () => {
        if (!lookedUpAccount) return;

        var account = lookedUpAccount;
        if (!account.hasOwnBranch && regBranchToggle.length && regBranchToggle.is(':checked')) {
            if (!regBranchSelect.val()) {
                helper.showLookupError('Select the branch, or switch the branch option off.');
                return;
            }
            account.branchCode = regBranchSelect.val();
            // The name alone, as the saved registration prints it ("Branch 01"), not the option's "01 — Branch 01".
            var option = regBranchSelect.find('option:selected');
            account.branchName = option.attr('data-name') || option.text();
        }
        selectedAccounts.push(account);
        helper.renderAccounts();
        helper.resetLookup();
        regAccountNumberInput.val('').focus();
    },

    removeAccount: (number) => {
        selectedAccounts = selectedAccounts.filter(function (a) { return a.accountNumber !== number; });
        helper.renderAccounts();
    },

    resendAuthToken: (useAlternateChannel) => {
        var url = useAlternateChannel
            ? '/api/back-office/zimra/registration/resendToken/alternateChannel'
            : '/api/back-office/zimra/registration/resendToken';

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

    /** The current nomination, in the shape the wizard edits. */
    registeredSet: () => (registeredAccounts || []).map(function (a) {
        return {
            accountNumber: a.accountNumber,
            branchCode: a.branchId || null,
            holderName: a.name || '',
            currency: a.currency,
            branchName: a.branchName || '',
            hasOwnBranch: !helper.isGeneralLedger(a.accountNumber)
        };
    }),

    /** Core banking tells a general ledger from a customer account by length alone: six characters. */
    isGeneralLedger: (number) => String(number || '').length === 6,

    /**
     * The mask the server prints everywhere else (core Util.maskAccountNumber): first five and last four
     * of an account, first two and last two of a general ledger. An account just looked up has no server
     * mask yet, and masked any other way the same account reads differently here and on the saved page.
     */
    mask: (number) => {
        var value = String(number || '');
        if (value.length < 3) return value;
        var keep = value.length < 5 ? [1, 1] : value.length < 7 ? [2, 2] : [5, 4];
        if (keep[0] + keep[1] >= value.length) return value;
        return value.substring(0, keep[0])
            + '*'.repeat(value.length - keep[0] - keep[1])
            + value.slice(-keep[1]);
    },

    accountLabel: (account) => {
        var label = helper.mask(account.accountNumber) + ' - ' + (account.currency || '')
            + (account.holderName ? ' - ' + account.holderName : '');
        return account.branchName ? label + ' (' + account.branchName + ')' : label;
    },

    /** One account is the same nomination only when its number AND its branch are unchanged. */
    accountKey: (account) => account.accountNumber + '|' + (account.branchCode || ''),

    renderAccounts: () => {
        var list = $('#regAccountsList');
        list.empty();
        selectedAccounts.forEach(function (account) {
            // Holder names come from core banking, but they are still interpolated into HTML.
            list.append(
                '<li class="list-group-item text-dark">'
                + '<div class="d-flex flex-wrap justify-content-between align-items-center gap-2">'
                + '<span class="text-break">' + escapeHtml(helper.accountLabel(account)) + '</span>'
                + '<button type="button" class="btn btn-soft-danger remove-account-btn" data-account="'
                + escapeHtml(account.accountNumber) + '" aria-label="Remove account '
                + escapeHtml(helper.mask(account.accountNumber)) + '">'
                + '<i class="bi-x-circle me-1"></i> Remove</button>'
                + '</div></li>');
        });
        toggleElementVisibility('regAccountsEmpty', selectedAccounts.length === 0);
    },

    resetLookup: (keepNumber) => {
        lookedUpAccount = null;
        toggleElementsVisibility(['regLookupErrorAlert', 'regLookupResultDiv']);
        helper.toggleBranchElement('regBranchSwitchDiv', false);
        helper.toggleBranchElement('regBranchSelectDiv', false);
        if (regBranchToggle.length) regBranchToggle.prop('checked', false);
        if (regBranchSelect.length) regBranchSelect.val('');
        if (keepNumber !== true) regAccountNumberInput.val('');
    },

    showLookupError: (message) => {
        $('#regLookupErrorText').text(message);
        toggleElementVisibility('regLookupErrorAlert', true);
    },

    showLookupResult: (number, response) => {
        // The transfer page joins the two name fields the same way; a general ledger carries its name in the first.
        var name = ((response.firstName || '') + ' ' + (response.lastName || '')).trim();
        var hasOwnBranch = !isNullOrUndefined(response.branchId) && String(response.branchId).trim().length > 0;
        lookedUpAccount = {
            accountNumber: number,
            branchCode: hasOwnBranch ? response.branchId : null,
            holderName: name,
            currency: response.currency,
            branchName: response.branchName || '',
            hasOwnBranch: hasOwnBranch
        };
        $('#regLookupName').text(name || '- - -');
        $('#regLookupNumber').text(helper.mask(number));
        $('#regLookupCurrency').text(response.currency || '- - -');
        $('#regLookupType').text(response.type || '- - -');
        $('#regLookupBranch').text(response.branchName || (hasOwnBranch ? response.branchId : 'None on record'));
        toggleElementVisibility('regLookupResultDiv', true);
        helper.toggleBranchElement('regBranchSwitchDiv', !hasOwnBranch);
    },

    /** The branch controls are only rendered when a branch list is configured. */
    toggleBranchElement: (elementId, show) => {
        if ($('#' + elementId).length) {
            toggleElementVisibility(elementId, show);
        }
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
        var registered = helper.registeredSet();
        var registeredKeys = registered.map(helper.accountKey);
        var selectedKeys = selectedAccounts.map(helper.accountKey);
        var added = selectedAccounts.filter(function (a) { return registeredKeys.indexOf(helper.accountKey(a)) < 0; });
        var removed = registered.filter(function (a) { return selectedKeys.indexOf(helper.accountKey(a)) < 0; });
        var kept = selectedAccounts.filter(function (a) { return registeredKeys.indexOf(helper.accountKey(a)) >= 0; });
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

        // Informational only: a payment waiting on an account that is leaving the set is refused when it
        // is approved. The server does not block the change.
        var stillSelected = selectedAccounts.map(function (a) { return a.accountNumber; });
        var stranded = (openPayments || []).filter(function (p) {
            return (p.status === 'INITIATED' || p.status === 'PARTIALLY_APPROVED')
                // The payment's source account reaches the browser masked, so the last four digits are
                // all there is to match on. Good enough for a warning; the server decides at approval.
                && removed.some(function (a) {
                    return String(a.accountNumber).slice(-4) === String(p.sourceAccount || '').slice(-4)
                        && stillSelected.indexOf(a.accountNumber) < 0;
                });
        });
        $('#regOpenPaymentsList').html(stranded.map(function (p) {
            return escapeHtml(formatAmount(p.amount, p.currency) + ' captured '
                + moment(p.created).format("DD MMM YYYY HH:mm") + ' by ' + (p.initiatorName || 'another user'));
        }).join('<br>'));
        toggleElementVisibility('regOpenPaymentsAlert', stranded.length > 0);

        // Removing every account would be deregistering, which this page does not do; nothing to save
        // either when the set and the TIN both stand as they are.
        var noAccounts = selectedAccounts.length === 0;
        reviewHasChanges = !noAccounts && (tinChanged || added.length > 0 || removed.length > 0);
        toggleElementVisibility('regNoAccountsAlert', noAccounts);
        toggleElementVisibility('regNoChangesAlert', !noAccounts && !reviewHasChanges);
        toggleElementVisibility('regConfirmSwitchDiv', reviewHasChanges);
        toggleElementVisibility('regSaveBtn', reviewHasChanges);
    },

    fillAccountRow: (rowId, valueId, accounts) => {
        // The review shows holder names in full: the person about to enter their code reads whose
        // accounts they are registering.
        // One block per account: each reads as its own line, on a phone and to a screen reader alike.
        var html = accounts.map(function (account) {
            return '<span class="d-block">' + escapeHtml(helper.accountLabel(account)) + '</span>';
        }).join('');
        $('#' + valueId).html(html);
        toggleElementVisibility(rowId, accounts.length > 0);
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
