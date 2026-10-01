let invoiceForm, invoiceNumberInput, amountInput, settlementAccountInput, currencyInput;
let issueDateInput, dueDateInput, debtorInput, narrationInput, invoiceDocumentInput, invoiceDocumentDisplay;
let summaryInvoiceNumber, summaryAmount, summaryCurrency, summarySettlementAccount;
let summaryIssueDate, summaryDueDate, summaryDebtorName;
let summaryNarration, summaryNarrationRow;
let pricingTenor, pricingDiscountRate, pricingDiscountAmount, pricingFeeAmount, pricingNetAmount;
let confirmationSwitch, recourseTermsSwitch, summaryContinueBtn;
let authHeader, authSpinnerDiv, authSpinnerText, authProcessingDisplayDiv;
let authReferenceDisplayDiv, authInputDisplayDiv, noAuthDisplayDiv;
let deliveryChannelSpan, verificationCodeSpan, authCodeInput;
let actionIdHiddenInput, invoiceIdHiddenInput, tokenReferenceHiddenInput;
let invoiceFinishFooter, viewInvoiceBtn, deferAuthBtn, invoiceAuthorizeDiv, invoiceAuthorizeBtn, authBackToEditBtn;
let invoiceProcessingDisplayDiv, invoiceResponseDisplayDiv;
let invoiceSuccessImageDiv, invoiceErrorImageDiv, invoiceResponseMessageHeader, viewInvoiceResultBtn;
let invoiceReferenceHeader;

let debtors = [];
let readyToInitiate = false;

// supporting-document limits — mirror AttachmentPolicies.INVOICE_POLICY (server enforces too)
const MAX_DOCUMENTS = 5;
const MAX_DOCUMENT_BYTES = 50 * 1024 * 1024;

const setup = {
    bindUI: () => {
        invoiceForm = $('#invoiceForm');
        invoiceNumberInput = $('#invoiceNumberInput');
        amountInput = $('#amountInput');
        settlementAccountInput = $('#settlementAccountInput');
        currencyInput = $('#currencyInput');
        invoiceDocumentInput = $('#invoiceDocumentInput');
        invoiceDocumentDisplay = $('#summaryDocument');
        issueDateInput = $('#issueDateInput');
        dueDateInput = $('#dueDateInput');
        debtorInput = $('#debtorInput');
        narrationInput = $('#narrationInput');
        summaryInvoiceNumber = $('#summaryInvoiceNumber');
        summaryAmount = $('#summaryAmount');
        summaryCurrency = $('#summaryCurrency');
        summarySettlementAccount = $('#summarySettlementAccount');
        summaryIssueDate = $('#summaryIssueDate');
        summaryDueDate = $('#summaryDueDate');
        summaryDebtorName = $('#summaryDebtorName');
        summaryNarration = $('#summaryNarration');
        summaryNarrationRow = $('#summaryNarrationRow');
        pricingTenor = $('#pricingTenor');
        pricingDiscountRate = $('#pricingDiscountRate');
        pricingDiscountAmount = $('#pricingDiscountAmount');
        pricingFeeAmount = $('#pricingFeeAmount');
        pricingNetAmount = $('#pricingNetAmount');
        confirmationSwitch = $('#confirmationSwitch');
        recourseTermsSwitch = $('#recourseTermsSwitch');
        summaryContinueBtn = $('#summaryContinueBtn');
        authHeader = $('#authHeader');
        authSpinnerDiv = $('#authSpinnerDiv');
        authSpinnerText = $('#authSpinnerText');
        authProcessingDisplayDiv = $('#authProcessingDisplayDiv');
        authReferenceDisplayDiv = $('#authReferenceDisplayDiv');
        authInputDisplayDiv = $('#authInputDisplayDiv');
        noAuthDisplayDiv = $('#noAuthDisplayDiv');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        authCodeInput = $('#authCodeInput');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        invoiceIdHiddenInput = $('#invoiceIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        invoiceFinishFooter = $('#invoiceFinishFooter');
        viewInvoiceBtn = $('#viewInvoiceBtn');
        authBackToEditBtn = $('#authBackToEditBtn');
        deferAuthBtn = $('#deferAuthBtn');
        invoiceAuthorizeDiv = $('#invoiceAuthorizeDiv');
        invoiceAuthorizeBtn = $('#invoiceAuthorizeBtn');
        invoiceProcessingDisplayDiv = $('#invoiceProcessingDisplayDiv');
        invoiceResponseDisplayDiv = $('#invoiceResponseDisplayDiv');
        invoiceSuccessImageDiv = $('#invoiceSuccessImageDiv');
        invoiceErrorImageDiv = $('#invoiceErrorImageDiv');
        invoiceResponseMessageHeader = $('#invoiceResponseMessageHeader');
        viewInvoiceResultBtn = $('#viewInvoiceResultBtn');
        invoiceReferenceHeader = $('#invoiceReferenceHeader');
    },
    bindEvents: () => {
        // Settlement account change → update currency (held in hidden input only)
        settlementAccountInput.on('change', function () {
            var selected = $(this).find(':selected');
            var currency = selected.data('currency') || '';
            currencyInput.val(currency);
        });

        // Amount validation
        amountInput.on('input', function () {
            var value = $(this).val();
            var regex = /^\d+(\.\d{0,2})?$/;
            if (regex.test(value)) {
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                $(this).removeClass('is-valid').addClass('is-invalid');
            }
        });

        // Facility-expiry guard — the bank can't fund an invoice due after the supplier's facility
        // expiry, so block it client-side instead of waiting for the server to reject on submit.
        // ISO dates (yyyy-MM-dd) compare correctly as strings.
        if (facilityLimitExpiry) {
            dueDateInput.attr('max', facilityLimitExpiry);
        }
        dueDateInput.on('change input', function () {
            var due = $(this).val();
            if (facilityLimitExpiry && due && due > facilityLimitExpiry) {
                this.setCustomValidity('Due date is after your facility expiry ('
                    + moment(facilityLimitExpiry).format('DD MMM YYYY') + ')');
                $(this).removeClass('is-valid').addClass('is-invalid');
            } else {
                this.setCustomValidity('');
                $(this).removeClass('is-invalid');
            }
        });

        // Resend token buttons
        $('.resendTokenBtn').click(function () {
            events.resendToken(false);
        });

        $('.resendTokenAlternateChannelBtn').click(function () {
            events.resendToken(true);
        });

        // Defer authorization
        deferAuthBtn.click(function () {
            displayToaster('Invoice Submitted', 'Invoice submitted. You can authorize it later.', 'success');
            setTimeout(function () {
                window.location.href = '/invoice-discounting/' + invoiceIdHiddenInput.val();
            }, 1500);
        });

        // Recover from a failed submission without hunting the progress stepper
        authBackToEditBtn.click(function () {
            readyToInitiate = false;
            // a backward jump through the stepper: stepFormDirectionAware routes it through onPrevStep,
            // which resets the authorization step and the summary acceptances
            var detailsLink = document.querySelector(
                '#invoiceStepFormProgress [data-hs-step-form-next-options*="invoiceDetailsStep"]');
            if (detailsLink) detailsLink.click();
        });
    },
    loadDebtors: () => {
        $.ajax({
            type: "GET",
            url: "/api/client/invoice-discounting/debtors",
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    debtors = response;
                    // Only debtors whose approved supplier list names this organisation come back, so an
                    // empty list is a real state — say what it means rather than show an empty picker.
                    toggleElementVisibility('noDebtorsNote', response.length === 0);
                    var tomSelectInstance = debtorInput[0] ? debtorInput[0].tomselect : null;
                    if (tomSelectInstance) {
                        response.forEach(function (debtor) {
                            tomSelectInstance.addOption({
                                value: debtor.id,
                                text: debtor.name
                            });
                        });
                        tomSelectInstance.refreshOptions(false);

                        // resubmit prefill: apply debtor selection now that the list is populated
                        if (typeof prefill !== 'undefined' && prefill && prefill.debtorParticipantId) {
                            tomSelectInstance.setValue(prefill.debtorParticipantId);
                        }
                    }
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to load debtors'), 'error');
            }
        });
    },
    applyPrefill: () => {
        // Resubmit flow: pre-populate scalar fields from a previously rejected/cancelled invoice.
        // Debtor selection is applied separately after loadDebtors completes (TomSelect needs the
        // option to exist before setValue). Settlement account and document are intentionally NOT
        // prefilled — settlement re-pick re-confirms the currency, and there's no document storage
        // backend to carry the upload.
        if (typeof prefill === 'undefined' || !prefill) return;

        if (prefill.invoiceNumber) invoiceNumberInput.val(prefill.invoiceNumber);
        if (prefill.amount) amountInput.val(prefill.amount);
        if (prefill.issueDate) issueDateInput.val(prefill.issueDate);
        if (prefill.dueDate) dueDateInput.val(prefill.dueDate);
        if (prefill.narration) narrationInput.val(prefill.narration);

        displayToaster('Resubmitting',
            'Form pre-filled from your previous invoice — re-select the settlement account and re-upload your supporting documents.',
            'info');
    },
    initializeComponents: () => {
        HSCore.components.HSTomSelect.init('.js-select');
        HSBsValidation.init('.js-validate');
    },
    initializeStepForm: () => {
        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("invoiceStepFormProgress").style.display = 'none';
                document.getElementById("invoiceStepFormContent").style.display = 'none';
                document.getElementById("invoiceStepSuccessMessage").style.display = 'block';
                events.approveInvoice();
            },
            onNextStep: function () {
                // onNextStep fires for EVERY transition, including backward jumps via the progress
                // stepper. Only initiate once we have actually landed on the authorization step, so a
                // stale readyToInitiate flag can never fire submission on an unrelated transition.
                var authEl = document.getElementById('invoiceAuthorizationStep');
                if (readyToInitiate && authEl && getComputedStyle(authEl).display !== 'none') {
                    readyToInitiate = false;
                    events.initiateInvoice();
                    helper.scrollToTop();
                    return;
                }
                // Populate the summary only when arriving on it; landing on any other step clears the
                // pending-initiate flag so a later forward step can't auto-submit a half-edited form.
                var summaryEl = document.getElementById('invoiceSummaryStep');
                if (summaryEl && getComputedStyle(summaryEl).display !== 'none') {
                    helper.populateSummary();
                } else {
                    readyToInitiate = false;
                }
                helper.scrollToTop();
            },
            onPrevStep: function () {
                // Reset the authorization step and clear the summary acceptances on any backward step
                helper.resetAuthDisplay();
                confirmationSwitch.prop('checked', false);
                recourseTermsSwitch.prop('checked', false);
                readyToInitiate = false;
            }
        }));
    }
}

const events = {
    initiateInvoice: () => {
        const submitBtn = $('#summaryContinueBtn');

        // Start every attempt from a clean processing state so a prior failure's "Request failed"
        // header / red message / Back to Details button never bleed into this run.
        helper.resetAuthDisplay();

        const fileEl = invoiceDocumentInput && invoiceDocumentInput[0];
        const files  = fileEl && fileEl.files ? Array.prototype.slice.call(fileEl.files) : [];
        // The documents are required at the schedule step, so these are backstops. Surface them as a
        // proper failed state (with Back to Details recovery) — never leave the spinner spinning.
        if (files.length === 0) {
            helper.showRequestFailed('Please attach at least one supporting document before submitting.');
            return;
        }
        if (files.length > MAX_DOCUMENTS) {
            helper.showRequestFailed('You can attach at most ' + MAX_DOCUMENTS + ' supporting documents.');
            return;
        }
        const oversize = files.find(function (f) { return f.size > MAX_DOCUMENT_BYTES; });
        if (oversize) {
            helper.showRequestFailed('Each document must be 50MB or smaller — "' + oversize.name + '" is too large.');
            return;
        }

        disableFormSubmit(true, submitBtn);
        authHeader.text(files.length > 1 ? 'Uploading supporting documents' : 'Uploading supporting document');

        // Upload every file as its own session; show a simple "x of n" counter rather than a per-file
        // percentage, since parallel uploads make a single percentage meaningless.
        var uploaded = 0;
        authSpinnerText.text('0 of ' + files.length + ' uploaded');
        var uploads = files.map(function (file) {
            return uploadAttachment(file, 'INVOICE', null, 'INVOICE', { deferComplete: true })
                .then(function (staged) {
                    uploaded += 1;
                    authSpinnerText.text(uploaded + ' of ' + files.length + ' uploaded');
                    return staged;
                });
        });

        Promise.all(uploads).then(function (stagedList) {
            authHeader.text('Submitting invoice');
            authSpinnerText.text('');

            const invoiceRequest = helper.getInvoiceRequest();
            invoiceRequest.attachmentSessionIds = stagedList.map(function (s) { return s.sessionId; });

            $.ajax({
                type: 'POST',
                url: '/api/client/invoice-discounting/initiate',
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(invoiceRequest),
                success: function (response) {
                    stagedList.forEach(function (s) { localStorage.removeItem(s.fingerprint); });
                    invoiceIdHiddenInput.val(response.resourceId);
                    viewInvoiceBtn.attr('href', '/invoice-discounting/' + response.resourceId);
                    viewInvoiceResultBtn.attr('href', '/invoice-discounting/' + response.resourceId);
                    helper.showAuthStep(response);
                },
                error: function (xhr) {
                    helper.showRequestFailed(getSafeErrorMessage(xhr, 'Failed to submit invoice. Please try again.'));
                },
                complete: function () { disableFormSubmit(false, submitBtn); }
            });
        }, function (xhr) {
            disableFormSubmit(false, submitBtn);
            helper.showRequestFailed(getSafeErrorMessage(xhr, 'Upload failed. Please try again.'));
        });
    },

    approveInvoice: () => {
        var authCode = authCodeInput.val();

        $.ajax({
            type: 'POST',
            url: '/api/client/invoice-discounting/approve',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify({
                resourceId: invoiceIdHiddenInput.val(),
                actionId: actionIdHiddenInput.val(),
                token: authCode,
                reference: tokenReferenceHiddenInput.val(),
                // SIMPLE auth: the initiator is the final approver — carries the acceptance
                // they gave on the summary step into the approval call
                recourseTermsAccepted: recourseTermsSwitch.prop('checked')
            }),
            success: function (response) {
                // "003" here is the SIMPLE initiator's own final approval landing the invoice with the
                // DEBTOR for confirmation — a success, not the failure a bare code check reads it as.
                if (isSuccessfulResponse(response) || isResponseCode(response, '003')) {
                    invoiceResponseMessageHeader.text(isResponseCode(response, '003')
                        ? "Your invoice has been submitted and sent to the debtor for confirmation"
                        : "Your invoice has been submitted successfully!");
                    // approve returns the InvoiceDto, so this is the INVOICE reference (IBZ...), not the
                    // 2FA token reference that shares the field name on the initiate response above.
                    if (!isNullOrUndefined(response.reference)) {
                        invoiceReferenceHeader.text(`Reference: ${response.reference}`);
                        toggleElementVisibility('invoiceReferenceHeader', true);
                    }
                    toggleElementsVisibility(['invoiceResponseDisplayDiv', 'invoiceSuccessImageDiv'], true);
                    toggleElementsVisibility(['invoiceProcessingDisplayDiv', 'invoiceErrorImageDiv']);
                } else {
                    invoiceResponseMessageHeader.text('Request failed: ' + (response.responseDescription || 'Unknown error'));
                    toggleElementVisibility('invoiceResponseDisplayDiv', true);
                    toggleElementVisibility('invoiceProcessingDisplayDiv');
                }
            },
            error: function (xhr) {
                toggleElementsVisibility(['invoiceResponseDisplayDiv'], true);
                toggleElementVisibility('invoiceProcessingDisplayDiv');
                var message = getSafeErrorMessage(xhr, 'Invoice approval failed. Please try again.');
                invoiceResponseMessageHeader.text('Request failed: ' + message);
            }
        });
    },

    resendToken: (useAlternateChannel) => {
        var url = useAlternateChannel
            ? '/api/client/invoice-discounting/resendToken/alternateChannel'
            : '/api/client/invoice-discounting/resendToken';

        $.ajax({
            url: url,
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: actionIdHiddenInput.val(),
                tokenReference: tokenReferenceHiddenInput.val()
            }),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    tokenReferenceHiddenInput.val(response.tokenReference);
                    verificationCodeSpan.text(response.tokenReference);
                    deliveryChannelSpan.text(response.deliveryChannel || 'email');
                    displayToaster('Code Sent', 'A new verification code has been sent', 'success');
                } else {
                    displayToaster('Request failed', response.responseDescription || 'Failed to resend code', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to resend code'), 'error');
            }
        });
    }
}

const helper = {
    getInvoiceRequest: () => {
        // Supplier name is denormalised server-side from the logged-in participant —
        // we don't collect it on the form.
        return {
            invoiceNumber: invoiceNumberInput.val(),
            amount: amountInput.val(),
            currency: currencyInput.val(),
            settlementAccount: settlementAccountInput.val(),
            issueDate: issueDateInput.val(),
            dueDate: dueDateInput.val(),
            debtorParticipantId: debtorInput.val(),
            narration: narrationInput.val(),
            recourseTermsAccepted: recourseTermsSwitch.prop('checked')
        };
    },

    populateSummary: () => {
        summaryInvoiceNumber.text(invoiceNumberInput.val());
        // '' = no symbol: #summaryCurrency beside it already renders the code (was "USD $5,000.00")
        summaryAmount.text(formatAmount(amountInput.val(), ''));
        summaryCurrency.text(currencyInput.val());
        // Display the masked option label (e.g. "0153*****2001 - USD"), never the UUID or raw number
        var settlementOption = settlementAccountInput.find(':selected');
        summarySettlementAccount.text(settlementOption.length ? settlementOption.text() : '');
        summaryIssueDate.text(moment(issueDateInput.val()).format("DD MMM YYYY"));
        summaryDueDate.text(moment(dueDateInput.val()).format("DD MMM YYYY"));

        // Debtor name
        var selectedDebtor = debtors.find(d => d.id === debtorInput.val());
        summaryDebtorName.text(selectedDebtor ? selectedDebtor.name : debtorInput.val());

        // Narration
        var narration = narrationInput.val();
        if (narration && narration.trim() !== '') {
            summaryNarration.text(narration);
            toggleElementVisibility('summaryNarrationRow', true);
        } else {
            toggleElementVisibility('summaryNarrationRow', false);
        }

        // Supporting documents — list every selected filename
        var fileEl = invoiceDocumentInput && invoiceDocumentInput[0];
        if (fileEl && fileEl.files && fileEl.files.length > 0) {
            var names = Array.prototype.slice.call(fileEl.files)
                .map(function (f) { return f.name; })
                .join(', ');
            invoiceDocumentDisplay.text(names);
            toggleElementVisibility('summaryDocumentRow', true);
        } else {
            toggleElementVisibility('summaryDocumentRow', false);
        }

        // Indicative pricing
        helper.calculateIndicativePricing();

        // Mark that the next "Continue" should trigger initiation
        readyToInitiate = true;
    },

    showAuthStep: (response) => {
        // Promote the wizard to the appropriate auth display once invoice + attachment
        // have both landed. SIMPLE auth gets inline self-approval; BASIC/EXTENDED ends
        // here and approval is handled from the details page by the next user.
        if (isSuccessfulResponse(response)) {
            actionIdHiddenInput.val(response.actionId);
            tokenReferenceHiddenInput.val(response.reference);

            toggleElementsVisibility(['deferAuthBtn', 'invoiceAuthorizeBtn', 'invoiceAuthorizeDiv'], true);
            toggleElementsVisibility(['invoiceFinishFooter'], true);
            toggleElementVisibility('authProcessingDisplayDiv');

            if (response.twoFactorAuthEnabled) {
                authHeader.text("2-Step Authorization");
                verificationCodeSpan.text(response.reference);
                deliveryChannelSpan.text(response.deliveryChannel);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                $('#twoStepCodeInput1').focus();
            } else {
                authHeader.text("Invoice Authorization");
                toggleElementsVisibility(['noAuthDisplayDiv'], true);
            }
        } else if (isResponseCode(response, '003')) {
            // BASIC/EXTENDED: invoice was created and queued for another approver.
            // Mirror transfer's "Transaction Initiated" success state.
            authHeader.text("Invoice Initiated");
            toggleElementsVisibility(['authSpinnerDiv', 'authImageDiv']);
            toggleElementsVisibility(['viewInvoiceBtn', 'invoiceFinishFooter', 'invoiceInitiatedImageDiv'], true);
            authSpinnerText.text(response.responseDescription);
        } else {
            // Server-side rejection (cap, age, debtor limit, duplicate, etc.).
            helper.showRequestFailed(response.responseDescription || 'Unknown error');
        }
    },

    showRequestFailed: (message) => {
        // Unified rejection display for every failure point in the wizard:
        // upload session creation, chunk PUT, /initiate HTTP error, /initiate responseCode != "000".
        // Mirrors transfer's "Request failed" pattern — error illustration, red text, no view button.
        // Staged upload session (if any) is left server-side and GC'd after 24h.
        authHeader.text("Request failed");
        toggleElementsVisibility(['authSpinnerDiv', 'authImageDiv', 'invoiceInitiatedImageDiv',
                'viewInvoiceBtn', 'deferAuthBtn', 'invoiceAuthorizeDiv']);
        // show the error illustration + footer, with a Back to Details button so the user can
        // fix the input and retry instead of being stranded on the failure screen
        toggleElementsVisibility(['invoiceFinishFooter', 'invoiceAuthErrorImageDiv', 'authBackToEditBtn'], true);
        manageElementClass(authSpinnerText, 'text-primary');
        manageElementClass(authSpinnerText, 'text-danger', true);
        authSpinnerText.text(message);
    },

    resetAuthDisplay: () => {
        // Restore the authorization step to its pristine "processing" look, clearing any residual
        // success/initiated/failed state from a previous attempt. Called before each (re)submission.
        authHeader.text("Processing Request");
        authSpinnerText.text('');
        manageElementClass(authSpinnerText, 'text-danger');
        manageElementClass(authSpinnerText, 'text-primary', true);
        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'noAuthDisplayDiv',
                'invoiceAuthErrorImageDiv', 'invoiceInitiatedImageDiv', 'invoiceFinishFooter',
                'viewInvoiceBtn', 'deferAuthBtn', 'invoiceAuthorizeDiv', 'invoiceAuthorizeBtn',
                'authBackToEditBtn'], false);
        toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
    },

    calculateIndicativePricing: () => {
        // Rates are this supplier's own (set by credit with the facility limit). If either is unset
        // the pricing card is omitted server-side via th:if, so there's nothing to populate — and the
        // guard stays because hiding the panel beats rendering NaN.
        // The server recomputes all of this at submit and stores the result on the invoice; keep the
        // arithmetic below identical to InvoiceDiscountingServiceImpl.snapshotPricing or the quote the
        // customer saw and the quote we recorded will disagree.
        if (discountRate == null || feeRate == null) {
            return;
        }

        var amount = parseFloat(amountInput.val()) || 0;
        var dueDate = dueDateInput.val();
        var today = new Date();
        var due = new Date(dueDate);
        var tenorDays = Math.ceil((due - today) / (1000 * 60 * 60 * 24));

        if (tenorDays < 1) tenorDays = 0;

        var discountAmount = (amount * discountRate / 100) * (tenorDays / 365);
        var feeAmount = amount * feeRate / 100;
        var netAmount = amount - discountAmount - feeAmount;

        var currency = currencyInput.val() || '';

        pricingTenor.text(tenorDays + ' days');
        pricingDiscountRate.text(Number(discountRate).toFixed(2) + '% p.a.');
        pricingDiscountAmount.text(formatAmount(discountAmount, currency + ' '));
        pricingFeeAmount.text(formatAmount(feeAmount, currency + ' '));
        pricingNetAmount.text(formatAmount(netAmount, currency + ' '));
    },

    updateAuthCode: () => {
        var code = '';
        $('.code-input').each(function () {
            code += $(this).val();
        });
        authCodeInput.val(code);

        if (code.length === 6) {
            invoiceAuthorizeBtn.prop('disabled', false);
        }
    },

    scrollToTop: (el) => {
        el = el || '.js-step-form';
        el = document.querySelector(el);
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.initializeComponents();
    setup.bindEvents();
    setup.loadDebtors();
    setup.initializeStepForm();
    setup.applyPrefill();
    initializeCsrf();
    initializeOtpEvents();
});
