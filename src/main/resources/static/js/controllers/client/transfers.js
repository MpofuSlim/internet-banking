let transferForm, sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput, viewTransactionBtn,
    transferFinishBtn, tranConfirmationSwitch, destinationBankInput, beneficiaryNameInput;
let imttWaiverSwitch, imttWaiverReasonInput, imttWaiverReasonDiv, includeBeneficiaryDetailsSwitch;
let beneficiaryIdHiddenInput, saveAsBeneficiarySwitch, beneficiaryAliasInput;
let beneficiarySearchInput, beneficiaryResultsList, beneficiarySearchDiv, beneficiaryChipDiv;
let chipInitials, chipName, chipDetails, beneficiaryChangeBtn, beneficiaryManualEntryLink, beneficiaryNoResultsDiv;
let beneficiaryBackToSearchDiv, beneficiaryBackToSearchLink;
let sourceAccountSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan, verificationCodeSpan;
let destinationBankSpan, destinationBranchSpan, beneficiaryNameSpan, imttWaiverReasonSpan, imttWaiverReasonSpanDiv;
let actionIdHiddenInput, tranIdHiddenInput, tokenReferenceHiddenInput;
let beneficiaryNameHiddenInput, beneficiaryAccountHiddenInput;
let twoStepCodeInput1, authCodeInput;
let authSpinnerText, tranResponseMessageHeader, tranReferenceHeader, tranAlertHeader, tranAlertText;
let authHeader, deliveryChannelSpan;
let telegraphicTransferDestinationCurrencyInput, telegraphicTransferSwiftCodeInput, telegraphicTransferBeneficiaryCountryInput, telegraphicTransferBeneficiaryTownInput;
let telegraphicTransferStreetInput, telegraphicTransferBuildingNameInput, telegraphicTransferSuburbInput;
let telegraphicTransferBranchCodeInput, telegraphicTransferSortCodeInput;
let telegraphicTransferIntermediarySwitch, telegraphicTransferIntermediarySwiftInput, telegraphicTransferIntermediaryIbanInput;
let telegraphicTransferPurposeCodeInput, telegraphicTransferInvoiceNoInput, telegraphicTransferBillOfEntryNoInput;
let telegraphicTransferSourceOfFundsInput;
let telegraphicTransferDeliveryPeriodInput, telegraphicTransferDocumentsInput, telegraphicTransferDocumentsList, telegraphicTransferDocumentsError;

const setup = {
    bindUI: () => {
        transferForm = $('#transferForm');
        sourceAccountInput = $('#tranSourceAccount');
        destinationAccountInput = $('#tranDestinationAccount');
        destinationBankInput = $('#transferDestinationBank');
        beneficiaryNameInput = $('#transferBeneficiaryName');
        tranAmountInput = $('#tranAmount');
        tranNarrationInput = $('#tranNarration');
        imttWaiverSwitch = $('#transferImttWaiverSwitch');
        tranConfirmationSwitch = $('#tranConfirmationSwitch');
        includeBeneficiaryDetailsSwitch = $('#includeBeneficiaryDetailsSwitch');
        imttWaiverReasonInput = $('#transferImttWaiverReason');
        imttWaiverReasonSpan = $('#imttWaiverReasonSpan');
        viewTransactionBtn = $('#viewTransactionBtn');
        transferFinishBtn = $('#transferFinishBtn');
        sourceAccountSpan = $('#sourceAccountSpan');
        destinationAccountSpan = $('#destinationAccountSpan');
        narrationSpan = $('#narrationSpan');
        currencySpan = $('#currencySpan');
        amountSpan = $('#amountSpan');
        authHeader = $('#authHeader');
        destinationBankSpan = $('#destinationBankSpan');
        destinationBranchSpan = $('#destinationBranchSpan');
        beneficiaryNameSpan = $('#beneficiaryNameSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tranIdHiddenInput = $('#tranIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        beneficiaryNameHiddenInput = $('#beneficiaryNameHiddenInput');
        beneficiaryAccountHiddenInput = $('#beneficiaryAccountHiddenInput');
        beneficiarySearchInput = $('#beneficiarySearchInput');
        beneficiaryResultsList = $('#beneficiaryResultsList');
        beneficiarySearchDiv = $('#beneficiarySearchDiv');
        beneficiaryChipDiv = $('#beneficiaryChipDiv');
        chipInitials = $('#chipInitials');
        chipName = $('#chipName');
        chipDetails = $('#chipDetails');
        beneficiaryChangeBtn = $('#beneficiaryChangeBtn');
        beneficiaryManualEntryLink = $('#beneficiaryManualEntryLink');
        beneficiaryNoResultsDiv = $('#beneficiaryNoResultsDiv');
        beneficiaryBackToSearchDiv = $('#beneficiaryBackToSearchDiv');
        beneficiaryBackToSearchLink = $('#beneficiaryBackToSearchLink');
        beneficiaryIdHiddenInput = $('#beneficiaryIdHiddenInput');
        saveAsBeneficiarySwitch = $('#saveAsBeneficiarySwitch');
        beneficiaryAliasInput = $('#beneficiaryAliasInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        authCodeInput = $('#authCodeInput');
        authSpinnerText = $('#authSpinnerText');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        tranReferenceHeader = $('#tranReferenceHeader');
        tranAlertText = $('#tranAlertText');
        tranAlertHeader = $('#tranAlertHeader');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        telegraphicTransferDestinationCurrencyInput = $('#telegraphicTransferDestinationCurrency');
        telegraphicTransferSourceOfFundsInput = $('#telegraphicTransferSourceOfFunds');
        telegraphicTransferSwiftCodeInput = $('#telegraphicTransferSwiftCodeInput');
        telegraphicTransferBeneficiaryCountryInput = $('#telegraphicTransferBeneficiaryCountry');
        telegraphicTransferBeneficiaryTownInput = $('#telegraphicTransferBeneficiaryTown');
        telegraphicTransferStreetInput = $('#telegraphicTransferStreet');
        telegraphicTransferBuildingNameInput = $('#telegraphicTransferBuildingName');
        telegraphicTransferSuburbInput = $('#telegraphicTransferSuburb');
        telegraphicTransferBranchCodeInput = $('#telegraphicTransferBranchCode');
        telegraphicTransferSortCodeInput = $('#telegraphicTransferSortCode');
        telegraphicTransferIntermediarySwitch = $('#telegraphicTransferIntermediarySwitch');
        telegraphicTransferIntermediarySwiftInput = $('#telegraphicTransferIntermediarySwiftInput');
        telegraphicTransferIntermediaryIbanInput = $('#telegraphicTransferIntermediaryIban');
        telegraphicTransferPurposeCodeInput = $('#telegraphicTransferPurposeCode');
        telegraphicTransferInvoiceNoInput = $('#telegraphicTransferInvoiceNo');
        telegraphicTransferBillOfEntryNoInput = $('#telegraphicTransferBillOfEntryNo');
        telegraphicTransferDeliveryPeriodInput = $('#telegraphicTransferDeliveryPeriod');
        telegraphicTransferDocumentsInput = $('#telegraphicTransferDocumentsInput');
        telegraphicTransferDocumentsList = $('#telegraphicTransferDocumentsList');
        telegraphicTransferDocumentsError = $('#telegraphicTransferDocumentsError');
    },
    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select')
        // wrapped so a jump back through the progress stepper also runs onPrevStep (helper.js)
        new HSStepForm('.js-step-form', stepFormDirectionAware('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            finish: () => {
                document.getElementById("transferStepFormProgress").style.display = 'none'
                document.getElementById("transferStepFormContent").style.display = 'none'
                document.getElementById("transferStepSuccessMessage").style.display = 'block'
                events.approveTransaction();
            },
            onNextStep: function () {
                //check if tran is ready to initiate
                if (helper.isTransactionReady()) {
                    events.initiateTransaction();
                } else {
                    helper.populateSummary();
                }

                helper.scrollToTop();
            },
            onPrevStep: function () {
                authHeader.text("Processing Request");
                tranConfirmationSwitch.prop('checked', false);
                imttWaiverSwitch.prop('checked', false);
                toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter', 'imttWaiverReasonDiv', 'imttWaiverReasonSpanDiv']);
                toggleElementsVisibility(['transferFinishBtn', 'tranDeferAuthBtn', 'transferAuthorizeBtn', 'transferAuthorizeDiv']);
                toggleElementVisibility('authProcessingDisplayDiv', true);
                toggleElementsVisibility(['tranAlertDiv', 'tranSummaryContinueBtn', 'tranConfirmationSwitchDiv']);
                // save-as-beneficiary block is only rendered for RTGS/Internal — Telegraphic omits it
                if (saveAsBeneficiarySwitch.length) {
                    toggleElementsVisibility(['saveAsBeneficiaryDiv', 'beneficiaryAliasDiv']);
                }
                saveAsBeneficiarySwitch.prop('checked', false);
                beneficiaryAliasInput.val('').attr('required', false);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("");
                helper.scrollToTop();
            }
        }));

        tranAmountInput.on('input', function () {
            let value = $(this).val();
            let regex = /^\d+(\.\d{0,2})?$/;
            if (regex.test(value) && parseFloat(value) > 0) {
                $(this).removeClass('is-invalid').addClass('is-valid');
            } else {
                $(this).removeClass('is-valid').addClass('is-invalid');
            }
        });

        // Currency prefix on amount, derived from selected source account
        const tranAmountCurrencyAddon = $('#tranAmountCurrencyAddon');
        const updateAmountCurrency = function () {
            // Telegraphic wires denominate the amount per the client's Amount Basis choice —
            // the basis-aware handler in telegraphicTransfer.init() owns the addon; re-deriving
            // from the source account here would silently flip the label.
            if (transferType === 'Telegraphic') {
                return;
            }
            const account = helper.getSelectedAccount(sourceAccountInput.val());
            tranAmountCurrencyAddon.text(account && account.currency ? account.currency : '—');
        };
        const sourceTomSelect = sourceAccountInput[0] && sourceAccountInput[0].tomselect;
        if (sourceTomSelect) sourceTomSelect.on('change', updateAmountCurrency);
        sourceAccountInput.on('change', updateAmountCurrency);

        imttWaiverSwitch.on('change', function () {
            toggleElementVisibility('imttWaiverReasonDiv', this.checked);
        });

        if (beneficiarySearchInput.length) {
            beneficiaryPicker.init();
        }

        if (transferType === 'Telegraphic') {
            telegraphicTransfer.init();
            initCharacterCounters();   // "N characters remaining" hints on maxlength fields (helper.js)
        }

        if (saveAsBeneficiarySwitch.length) {
            saveAsBeneficiarySwitch.on('change', function () {
                if (this.checked) {
                    toggleElementVisibility('beneficiaryAliasDiv', true);
                    beneficiaryAliasInput.attr('required', true);
                } else {
                    toggleElementVisibility('beneficiaryAliasDiv', false);
                    beneficiaryAliasInput.attr('required', false);
                }
            });
        }
    },
    onClickEvents: () => {
        $(document).on('click', '.resentTokenBtn', function () {
            events.resendAuthToken(false);
        });

        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            events.resendAuthToken(true);
        });

        $(document).on('click', '.tranDeferAuthBtn', function () {
            window.location.href = `/transactions/${tranIdHiddenInput.val()}`;
        });
    }
}

const events = {
    initiateTransaction: () => {
        const tranRequest = helper.getTransactionRequest();

        if (isNullOrUndefined(tranRequest)) {
            return;
        }

        // Telegraphic: chunk-upload the supporting documents first (upload-first flow);
        // the initiate request then carries the session ids and the server binds them
        // atomically with the transaction.
        if (transferType === 'Telegraphic') {
            telegraphicTransfer.uploadDocuments().then(function (staged) {
                tranRequest.attachmentSessionIds = staged.map(function (s) { return s.sessionId; });
                events.submitInitiate(tranRequest, staged);
            }, function (error) {
                authHeader.text("Document upload failed");
                toggleElementVisibility('authSpinnerDiv');
                manageElementClass(authSpinnerText, 'text-primary');
                manageElementClass(authSpinnerText, 'text-danger', true);
                authSpinnerText.text(getSafeErrorMessage(error, 'Failed to upload documents. Please go back and try again.'));
            });
        } else {
            events.submitInitiate(tranRequest, []);
        }
    },
    submitInitiate: (tranRequest, stagedUploads) => {
        let URL = '/api/client/transaction/initiate';
        let httpMethod = 'POST';

        if (!isNullOrUndefined(tranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(tranRequest),
                success: function (response) {
                    stagedUploads.forEach(function (s) {
                        if (s.fingerprint) localStorage.removeItem(s.fingerprint);
                    });
                    if (isSuccessfulResponse(response)) {
                        actionIdHiddenInput.val(response.actionId);
                        tranIdHiddenInput.val(response.resourceId);
                        tokenReferenceHiddenInput.val(response.reference);
                        viewTransactionBtn.attr('href', `/transactions/${response.resourceId}`);

                        toggleElementsVisibility(['tranDeferAuthBtn', 'transferAuthorizeBtn', 'transferAuthorizeDiv'], true)
                        toggleElementsVisibility(['tranFinishFooter'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');

                        if (response.twoFactorAuthEnabled) {
                            authHeader.text("2-Step Transaction Authorization");
                            verificationCodeSpan.text(response.reference);
                            deliveryChannelSpan.text(response.deliveryChannel);
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                            twoStepCodeInput1.focus();
                        } else {
                            authHeader.text("Transaction Authorization");
                            toggleElementsVisibility(['noAuthDisplayDiv'], true);
                        }
                    } else {
                        authHeader.text("Transaction Initiated");
                        transferFinishBtn.attr('href', `/transactions/${response.resourceId}`);
                        toggleElementsVisibility(['authSpinnerDiv', 'tranAuthImageDiv']);
                        toggleElementsVisibility(['transferFinishBtn', 'tranFinishFooter', 'tranInitiatedImageDiv'], true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (xhr) {
                    authHeader.text("Failed to initiate request");
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    const message = getSafeErrorMessage(xhr);
                    authSpinnerText.text(message);
                }
            });
        }
    },
    approveTransaction: () => {
        let URL = '/api/client/transaction/approve';
        let httpMethod = 'POST';
        const approveTranRequest = helper.getTransactionApprovalRequest();

        if (!isNullOrUndefined(approveTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(approveTranRequest),
                beforeSend: function (msg) {
                    disableFormSubmit(true, $('#transferAuthorizeBtn'));
                    disableFormSubmit(true, $('#tranDeferAuthBtn'));
                },
                success: function (response) {
                    // Telegraphic transfers never settle on the portal — a successful client
                    // authorization moves them to AUTH_APPROVED (responseCode "003") for back-office
                    // processing, so treat that as success rather than the generic "000" payment success.
                    var telegraphicSubmitted = transferType === 'Telegraphic'
                        && !isNullOrUndefined(response) && response.responseCode === '003';
                    // A transfer the server left PROCESSING is in flight, not failed — today only ZIPIT
                    // reaches this state, when the switch has not confirmed settlement yet. Keying off the
                    // SERVER'S status (rather than a copy of its response-code list) is what stops the two
                    // drifting: telling a customer "Request failed" for a payment that is still on its way
                    // invites them to send it a second time.
                    var awaitingSettlement = !isNullOrUndefined(response) && response.status === 'PROCESSING';
                    if (isSuccessfulResponse(response) || telegraphicSubmitted || awaitingSettlement) {
                        tranReferenceHeader.text(`Reference: ${response.reference}`);
                        tranResponseMessageHeader.text(telegraphicSubmitted || awaitingSettlement
                            ? "Your transfer has been submitted for processing"
                            : "Your transfer was successful!");
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
                        // Proof of payment only applies to SETTLED transfers — never to one still being
                        // processed by the bank or awaiting settlement confirmation from the switch.
                        if (!telegraphicSubmitted && !awaitingSettlement) {
                            toggleElementVisibility('tranProofOfPaymentParagraph', true);
                        }
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                    } else {
                        tranResponseMessageHeader.text(`Request failed: ${response.responseDescription}`)
                        toggleElementVisibility('tranResponseDisplayDiv', true);
                        toggleElementVisibility('tranProcessingDisplayDiv');
                    }
                },
                error: function (xhr) {
                    toggleElementsVisibility(['tranResponseDisplayDiv'], true);
                    toggleElementVisibility('tranProcessingDisplayDiv');
                    const message = getSafeErrorMessage(xhr, 'Transfer approval failed. Please try again.');
                    tranResponseMessageHeader.text(`Request failed: ${message}`);
                },
                complete: function () {
                    disableFormSubmit(false, $('#transferAuthorizeBtn'));
                    disableFormSubmit(false, $('#tranDeferAuthBtn'));
                }
            });
        }
    },
    getAccountDetails: (accountNumber) => {
        let accountName = "";
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());

        if (!isNullOrUndefined(accountNumber)) {
            $.ajax({
                type: "GET",
                url: `/api/client/${clientId}/account/${accountNumber}/inquiry?currency=${selectedAccount.currency}`,
                beforeSend: function () {
                    // Show a loading state while the beneficiary name resolves, instead of the
                    // static '- - -' placeholder sitting there until the inquiry returns.
                    beneficiaryNameSpan.text('Verifying...');
                },
                success: function (response) {
                    if (!isNullOrUndefined(response) && !isNullOrUndefined(response.currency) && !isNullOrUndefined(response.accountNumber)) {
                        //validate selected account currency and destination account currency
                        if (selectedAccount.currency === response.currency) {
                            beneficiaryNameHiddenInput.val(response.name);
                            beneficiaryAccountHiddenInput.val(response.accountNumber);
                            beneficiaryNameSpan.text(response.name);
                            toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
                        } else {
                            beneficiaryNameSpan.text('- - -');
                            tranAlertHeader.text("Cross currency not allowed");
                            tranAlertText.html('Source account currency (<span class="currency-source"></span>) differs from beneficiary account currency (<span class="currency-dest"></span>).<br>Please verify and try again.');
                            tranAlertText.find('.currency-source').text(selectedAccount.currency);
                            tranAlertText.find('.currency-dest').text(response.currency);
                            toggleElementVisibility('tranAlertDiv', true);
                        }
                    } else {
                        beneficiaryNameSpan.text('- - -');
                        tranAlertHeader.text("Beneficiary account not found");
                        tranAlertText.text("We could not find the beneficiary account, please verify and try again.");
                        toggleElementVisibility('tranAlertDiv', true);
                    }
                },
                error: function (response) {
                    destinationAccountSpan.text(`${accountNumber}`);
                    beneficiaryNameSpan.text('- - -');
                    tranAlertHeader.text("Failed to get beneficiary account details");
                    tranAlertText.text("Something went wrong looking up beneficiary account details, please try" +
                        " again later");
                    toggleElementVisibility('tranAlertDiv', true);
                }
            });
        } else {
            destinationAccountSpan.text(`${accountNumber}`);
            tranAlertHeader.text("Failed to get destination account details");
            tranAlertText.text("Something went wrong looking up destination account details, please try" +
                " again later");
            toggleElementVisibility('tranAlertDiv', true);
        }

        return accountName;
    },
    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/client/transaction/resendToken';

        if (useAlternateChannel) {
            URL = '/api/client/transaction/resendToken/alternateChannel';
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
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter']);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        displayToaster('Request processed', response.responseDescription, 'success');

                        if (useAlternateChannel) {
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                        }

                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to resend code. Please try again.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (response) {
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv', 'tranFinishFooter'], true);
                    twoStepCodeInput1.focus();
                }
            });
        }
    }
}

const helper = {
    populateSummary: () => {

        switch (transferType) {
            case 'Internal':
                events.getAccountDetails(destinationAccountInput.val());
                break;
            case 'ZIPIT':
                // ZIPIT needs no beneficiary name — the destination bank resolves the account holder.
                destinationBankSpan.text(destinationBankInput.find('option:selected').text());
                toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
                break;
            case 'RTGS':
                destinationBankSpan.text(destinationBankInput.find('option:selected').text());
                beneficiaryNameSpan.text(beneficiaryNameInput.val());
                toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
                break;
            case 'Telegraphic':
                telegraphicTransfer.populateSummary();
                toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
        }

        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());
        sourceAccountSpan.text(selectedAccount.mask);
        destinationAccountSpan.text(destinationAccountInput.val());
        narrationSpan.text(tranNarrationInput.val());
        currencySpan.text(selectedAccount.currency);
        // currencySpan already shows the code — bare number avoids "GBP $150.00"
        amountSpan.text(formatAmount(tranAmountInput.val(), ''));

        // TT amounts follow the Amount Basis choice: a beneficiary-side amount is in the transfer
        // currency; a debit-side amount keeps the source account's currency set above.
        if (transferType === 'Telegraphic'
            && telegraphicTransfer.selectedAmountBasis() !== 'DEBIT_AMOUNT') {
            currencySpan.text(telegraphicTransferDestinationCurrencyInput.val());
        }

        if (imttWaiverSwitch.is(':checked')) {
            imttWaiverReasonSpan.text(imttWaiverReasonInput.find('option:selected').text());
            toggleElementVisibility('imttWaiverReasonSpanDiv', true);
        }

        // Show save-as-beneficiary only in manual entry mode (no saved beneficiary selected)
        if (saveAsBeneficiarySwitch.length && (!beneficiaryIdHiddenInput.length || !beneficiaryIdHiddenInput.val())) {
            toggleElementVisibility('saveAsBeneficiaryDiv', true);
        }

    },
    scrollToTop: (el = '.js-step-form') => {
        el = document.querySelector(el)
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        })
    },
    getSelectedAccount(accountId) {
        return accounts.find(function (item) {
            return item.id === accountId;
        });
    },
    getTransactionRequest: () => {
        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());

        const commonProperties = {
            type: "TRANSFER",
            amount: tranAmountInput.val(),
            currency: selectedAccount.currency,
            narration: tranNarrationInput.val(),
            sourceAccountId: selectedAccount.id,
            beneficiaryAccount: destinationAccountInput.val(),
            beneficiaryDetailsOnStatement: includeBeneficiaryDetailsSwitch.is(':checked'),
            beneficiaryId: beneficiaryIdHiddenInput.length ? (beneficiaryIdHiddenInput.val() || null) : null
        };

        if (imttWaiverSwitch.is(':checked')) {
            commonProperties.imttWaived = true;
            commonProperties.imttWaiverReason = imttWaiverReasonInput.find('option:selected').text();
        }

        if (saveAsBeneficiarySwitch.length && saveAsBeneficiarySwitch.is(':checked')) {
            commonProperties.saveAsBeneficiary = true;
            commonProperties.beneficiaryAlias = beneficiaryAliasInput.val();
        }

        if ('Internal' === transferType &&
            !isNullOrUndefined(beneficiaryAccountHiddenInput.val()) &&
            commonProperties.beneficiaryAccount !== beneficiaryAccountHiddenInput.val()) {
            commonProperties.beneficiaryAccount = beneficiaryAccountHiddenInput.val();
            commonProperties.beneficiaryMsisdn = destinationAccountInput.val();
        }

        switch (transferType) {
            case 'Internal':
                return {
                    ...commonProperties,
                    extendedType: "INTERNAL",
                    beneficiaryName: beneficiaryNameHiddenInput.val()
                }
            case 'RTGS':
                return {
                    ...commonProperties,
                    extendedType: "RTGS",
                    beneficiaryBankId: destinationBankInput.val(),
                    beneficiaryBankName: destinationBankInput.find('option:selected').text(),
                    beneficiaryName: beneficiaryNameInput.val()
                }
            case 'ZIPIT':
                // No beneficiaryName — the destination bank resolves the account holder on the switch.
                return {
                    ...commonProperties,
                    extendedType: "ZIPIT",
                    beneficiaryBankId: destinationBankInput.val(),
                    beneficiaryBankName: destinationBankInput.find('option:selected').text()
                }
            case 'Telegraphic':
                return {
                    ...commonProperties,
                    extendedType: "TELEGRAPHIC",
                    // TT has no narration field — use the Purpose of Payment label as the
                    // transaction description.
                    narration: telegraphicTransfer.selectedPurposeOfPaymentLabel(),
                    // The amount is denominated per the Amount Basis choice: source account's
                    // currency when fixing the debit, transfer currency when fixing what the
                    // beneficiary receives.
                    currency: telegraphicTransfer.selectedAmountBasis() === 'DEBIT_AMOUNT'
                        ? selectedAccount.currency
                        : telegraphicTransferDestinationCurrencyInput.val(),
                    beneficiaryName: beneficiaryNameInput.val(),
                    beneficiaryBankName: telegraphicTransfer.selectedBankName(),
                    beneficiaryBankSwiftCode: telegraphicTransferSwiftCodeInput.val(),
                    telegraphicTransferRequest: telegraphicTransfer.getTelegraphicTransferRequest()
                }
        }
    },
    getTransactionApprovalRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val(),
            status: 'APPROVED'
        }
    },
    isTransactionReady: () => {
        switch (transferType) {
            case 'Internal':
                return areInputsValid([sourceAccountInput, destinationAccountInput, tranNarrationInput,
                    tranAmountInput, tranConfirmationSwitch]);
            case 'ZIPIT':
                // ZIPIT needs no beneficiary name (resolved by the destination bank).
                return areInputsValid([sourceAccountInput, destinationBankInput, destinationAccountInput, tranNarrationInput,
                    tranAmountInput, tranConfirmationSwitch]);
            case 'RTGS':
                return areInputsValid([sourceAccountInput, destinationBankInput, destinationAccountInput, beneficiaryNameInput, tranNarrationInput,
                    tranAmountInput, tranConfirmationSwitch]);
            case 'Telegraphic':
                return telegraphicTransfer.isReady();
            default:
                return false;
        }
    },
    getResendAuthTokenRequest: () => {
        return {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        }
    },
    resetAuthInputTextBox: () => {
        $('.code-input').val('');
    }
}

const beneficiaryPicker = {
    _lastQuery: '',
    _currencyFilter: null,
    _highlightedIndex: -1,
    _showAll: false,

    init: function () {
        // Sort by lastUsed descending (nulls last)
        savedBeneficiaries.sort(function (a, b) {
            if (!a.lastUsed && !b.lastUsed) return 0;
            if (!a.lastUsed) return 1;
            if (!b.lastUsed) return -1;
            return new Date(b.lastUsed) - new Date(a.lastUsed);
        });

        // Search keyup with debounce
        beneficiarySearchInput.on('input', debounce(function () {
            beneficiaryPicker._lastQuery = $(this).val();
            beneficiaryPicker._showAll = false;
            var results = beneficiaryPicker.search(beneficiaryPicker._lastQuery);
            beneficiaryPicker.renderResults(results);
        }, 250));

        // Keyboard navigation for search results
        beneficiarySearchInput.on('keydown', function (e) {
            var items = beneficiaryResultsList.find('.list-group-item-action:not(#beneficiaryShowAllLink)');
            if (items.length === 0) return;
            if (e.key === 'ArrowDown') {
                e.preventDefault();
                beneficiaryPicker._highlightedIndex = Math.min(beneficiaryPicker._highlightedIndex + 1, items.length - 1);
                beneficiaryPicker.highlightItem(items);
            } else if (e.key === 'ArrowUp') {
                e.preventDefault();
                beneficiaryPicker._highlightedIndex = Math.max(beneficiaryPicker._highlightedIndex - 1, -1);
                beneficiaryPicker.highlightItem(items);
            } else if (e.key === 'Enter') {
                e.preventDefault();
                if (beneficiaryPicker._highlightedIndex >= 0) {
                    var id = $(items[beneficiaryPicker._highlightedIndex]).data('id');
                    var beneficiary = savedBeneficiaries.find(function (b) { return b.id === id; });
                    if (beneficiary) {
                        beneficiaryPicker.select(beneficiary);
                    }
                }
            }
        });

        // Delegated click on result items
        beneficiaryResultsList.on('click', '.list-group-item-action', function () {
            var id = $(this).data('id');
            var beneficiary = savedBeneficiaries.find(function (b) { return b.id === id; });
            if (beneficiary) {
                beneficiaryPicker.select(beneficiary);
            }
        });

        // Show all results link
        beneficiaryResultsList.on('click', '#beneficiaryShowAllLink', function () {
            beneficiaryPicker._showAll = true;
            var results = beneficiaryPicker.search(beneficiaryPicker._lastQuery);
            beneficiaryPicker.renderResults(results);
        });

        // Change button
        beneficiaryChangeBtn.on('click', function () {
            beneficiaryPicker.deselect();
        });

        // Manual entry link
        beneficiaryManualEntryLink.on('click', function () {
            beneficiaryPicker.enterManually();
        });

        // Back to search from manual mode
        beneficiaryBackToSearchLink.on('click', function () {
            beneficiaryPicker.backToSearch();
        });

        // Filter beneficiaries when source account changes
        var sourceTS = sourceAccountInput[0] ? sourceAccountInput[0].tomselect : null;
        if (sourceTS) {
            sourceTS.on('change', function (value) {
                if (value) {
                    var account = helper.getSelectedAccount(value);
                    beneficiaryPicker._currencyFilter = account ? account.currency : null;
                } else {
                    beneficiaryPicker._currencyFilter = null;
                }
                // Re-render if in search mode
                if (isElementVisible('beneficiarySearchDiv')) {
                    beneficiaryPicker._showAll = false;
                    var results = beneficiaryPicker.search(beneficiaryPicker._lastQuery);
                    beneficiaryPicker.renderResults(results);
                }
            });
        }

        // Deep-link: check URL for ?beneficiaryId=
        var urlParams = new URLSearchParams(window.location.search);
        var deepLinkId = urlParams.get('beneficiaryId');
        if (deepLinkId) {
            var beneficiary = savedBeneficiaries.find(function (b) { return b.id === deepLinkId; });
            if (beneficiary) {
                beneficiaryPicker.select(beneficiary);
            }
        }
    },

    search: function (query) {
        var list = savedBeneficiaries;

        // Filter by source account currency if selected
        if (beneficiaryPicker._currencyFilter) {
            list = list.filter(function (b) {
                return !b.currency || b.currency === beneficiaryPicker._currencyFilter;
            });
        }

        if (!query || query.trim() === '') {
            return list;
        }
        var q = query.toLowerCase();
        return list.filter(function (b) {
            return (b.name && b.name.toLowerCase().indexOf(q) !== -1) ||
                   (b.accountNumber && b.accountNumber.toLowerCase().indexOf(q) !== -1) ||
                   (b.bankName && b.bankName.toLowerCase().indexOf(q) !== -1) ||
                   (b.accountName && b.accountName.toLowerCase().indexOf(q) !== -1);
        });
    },

    renderResults: function (results) {
        beneficiaryResultsList.empty();
        beneficiaryPicker._highlightedIndex = -1;

        if (results.length === 0) {
            // Show context-appropriate message
            if (beneficiaryPicker._currencyFilter && beneficiaryPicker._lastQuery) {
                beneficiaryNoResultsDiv.empty()
                    .append($('<i>').addClass('bi-search me-1'))
                    .append(document.createTextNode('No ' + beneficiaryPicker._currencyFilter + ' beneficiaries match your search'));
                manageElementClass(beneficiaryNoResultsDiv, 'text-muted');
                manageElementClass(beneficiaryNoResultsDiv, 'text-danger');
                manageElementClass(beneficiaryNoResultsDiv, 'text-warning', true);
            } else if (beneficiaryPicker._currencyFilter) {
                beneficiaryNoResultsDiv.empty()
                    .append($('<i>').addClass('bi-exclamation-triangle me-1'))
                    .append(document.createTextNode('No saved beneficiaries for ' + beneficiaryPicker._currencyFilter + ' accounts'));
                manageElementClass(beneficiaryNoResultsDiv, 'text-muted');
                manageElementClass(beneficiaryNoResultsDiv, 'text-warning');
                manageElementClass(beneficiaryNoResultsDiv, 'text-danger', true);
            } else {
                beneficiaryNoResultsDiv.empty()
                    .append($('<i>').addClass('bi-search me-1'))
                    .append(document.createTextNode('No beneficiaries match your search'));
                manageElementClass(beneficiaryNoResultsDiv, 'text-warning');
                manageElementClass(beneficiaryNoResultsDiv, 'text-danger');
                manageElementClass(beneficiaryNoResultsDiv, 'text-muted', true);
            }
            toggleElementVisibility('beneficiaryNoResultsDiv', true);
            return;
        }

        toggleElementVisibility('beneficiaryNoResultsDiv', false);

        var displayLimit = beneficiaryPicker._showAll ? results.length : 5;
        var visible = results.slice(0, displayLimit);

        visible.forEach(function (b) {
            var initials = beneficiaryPicker.getInitials(b.name);
            var detailParts = [];
            if (b.accountName) detailParts.push(b.accountName);
            detailParts.push(b.accountNumber);
            if (b.currency) detailParts.push(b.currency);
            if (b.bankName) detailParts.push(b.bankName);
            var detailLine = detailParts.join(' \u00b7 ');

            var item = $('<a href="javascript:;">').addClass('list-group-item list-group-item-action d-flex align-items-center').attr('data-id', b.id);
            var avatar = $('<span>').addClass('avatar avatar-sm avatar-soft-primary avatar-circle me-3')
                .append($('<span>').addClass('avatar-initials').text(initials));
            var content = $('<div>').addClass('flex-grow-1')
                .append($('<h5>').addClass('mb-0 text-inherit').text(b.name))
                .append($('<small>').addClass('text-muted').text(detailLine));
            item.append(avatar).append(content);
            beneficiaryResultsList.append(item);
        });

        // Show "show all" link if more results available
        if (!beneficiaryPicker._showAll && results.length > 5) {
            var showAllLink = $('<a href="javascript:;" class="list-group-item list-group-item-action text-center py-2" id="beneficiaryShowAllLink">' +
                '<small class="text-primary"><i class="bi-chevron-down me-1"></i>Show all ' + results.length + ' results</small>' +
            '</a>');
            beneficiaryResultsList.append(showAllLink);
        }

    },

    select: function (beneficiary) {
        // Set hidden input
        beneficiaryIdHiddenInput.val(beneficiary.id);

        // Auto-fill form fields and lock them
        destinationAccountInput.val(beneficiary.accountNumber);
        destinationAccountInput.prop('readonly', true);

        if (transferType === 'RTGS' || transferType === 'ZIPIT') {
            if (beneficiary.bankId && destinationBankInput.length) {
                var tomSelectInstance = destinationBankInput[0].tomselect;
                if (tomSelectInstance) {
                    tomSelectInstance.setValue(beneficiary.bankId);
                    tomSelectInstance.lock();
                }
            }
            if (beneficiary.accountName) {
                beneficiaryNameInput.val(beneficiary.accountName);
                beneficiaryNameInput.prop('readonly', true);
            }
        }

        // Hide back-to-search
        toggleElementVisibility('beneficiaryBackToSearchDiv', false);

        // Update chip
        var initials = beneficiaryPicker.getInitials(beneficiary.name);
        chipInitials.empty().append($('<span>').addClass('avatar-initials').text(initials));
        chipName.text(beneficiary.name);

        var chipParts = [];
        if (beneficiary.accountName) chipParts.push(beneficiary.accountName);
        chipParts.push(beneficiary.accountNumber);
        if (beneficiary.currency) chipParts.push(beneficiary.currency);
        if (beneficiary.bankName) chipParts.push(beneficiary.bankName);
        chipDetails.text(chipParts.join(' \u00b7 '));

        // Filter source accounts to matching currency
        if (beneficiary.currency) {
            beneficiaryPicker.filterSourceAccounts(beneficiary.currency);
        }

        // Switch to chip state
        toggleElementVisibility('beneficiarySearchDiv', false);
        toggleElementVisibility('beneficiaryChipDiv', true);
    },

    deselect: function () {
        // Clear hidden input and unlock auto-filled fields
        beneficiaryIdHiddenInput.val('');
        destinationAccountInput.val('');
        destinationAccountInput.prop('readonly', false);

        if (transferType === 'RTGS' || transferType === 'ZIPIT') {
            if (destinationBankInput.length) {
                var tomSelectInstance = destinationBankInput[0].tomselect;
                if (tomSelectInstance) {
                    tomSelectInstance.unlock();
                    tomSelectInstance.clear();
                }
            }
            beneficiaryNameInput.val('');
            beneficiaryNameInput.prop('readonly', false);
        }

        // Restore all source account options
        beneficiaryPicker.restoreSourceAccounts();

        // Switch back to manual mode with "Use a saved beneficiary" link
        toggleElementVisibility('beneficiaryChipDiv', false);
        toggleElementVisibility('beneficiaryBackToSearchDiv', true);
    },

    enterManually: function () {
        // Clear any selection
        beneficiaryIdHiddenInput.val('');

        // Restore all source account options
        beneficiaryPicker.restoreSourceAccounts();

        // Hide the entire picker, show manual mode controls
        toggleElementVisibility('beneficiarySearchDiv', false);
        toggleElementVisibility('beneficiaryChipDiv', false);
        toggleElementVisibility('beneficiaryBackToSearchDiv', true);
    },

    backToSearch: function () {
        // Hide link, show search panel
        toggleElementVisibility('beneficiaryBackToSearchDiv', false);
        toggleElementVisibility('beneficiarySearchDiv', true);

        // Render results and focus
        beneficiaryPicker._showAll = false;
        var results = beneficiaryPicker.search(beneficiaryPicker._lastQuery);
        beneficiaryPicker.renderResults(results);
        beneficiarySearchInput.val(beneficiaryPicker._lastQuery).focus();
    },

    filterSourceAccounts: function (currency) {
        beneficiaryPicker._rebuildSourceOptions(currency);
    },

    restoreSourceAccounts: function () {
        beneficiaryPicker._rebuildSourceOptions(null);
    },

    _rebuildSourceOptions: function (currency) {
        var tomSelect = sourceAccountInput[0] ? sourceAccountInput[0].tomselect : null;
        if (!tomSelect) return;

        var currentVal = tomSelect.getValue();
        tomSelect.clear(true);
        tomSelect.clearOptions();

        accounts.forEach(function (account) {
            if (!currency || account.currency === currency) {
                tomSelect.addOption({ value: account.id, text: account.mask + ' - ' + account.currency });
            }
        });
        tomSelect.refreshOptions(false);

        if (currentVal) {
            var stillValid = accounts.find(function (a) { return a.id === currentVal && (!currency || a.currency === currency); });
            if (stillValid) {
                tomSelect.setValue(currentVal, true);
            }
        }
    },

    getInitials: function (name) {
        if (!name) return '?';
        var words = name.trim().split(/\s+/);
        if (words.length >= 2) {
            return (words[0].charAt(0) + words[1].charAt(0)).toUpperCase();
        }
        return name.substring(0, 2).toUpperCase();
    },

    highlightItem: function (items) {
        items.removeClass('active');
        if (beneficiaryPicker._highlightedIndex >= 0 && beneficiaryPicker._highlightedIndex < items.length) {
            var target = $(items[beneficiaryPicker._highlightedIndex]);
            target.addClass('active');
            // Scroll highlighted item into view within results container
            var container = beneficiaryResultsList[0];
            var el = target[0];
            if (el.offsetTop + el.offsetHeight > container.scrollTop + container.clientHeight) {
                container.scrollTop = el.offsetTop + el.offsetHeight - container.clientHeight;
            } else if (el.offsetTop < container.scrollTop) {
                container.scrollTop = el.offsetTop;
            }
        }
    }
}

const telegraphicTransfer = {
    _files: [],
    _beneficiaryBank: null,
    _intermediaryBank: null,
    _maxFiles: 10,
    _maxFileBytes: 50 * 1024 * 1024,

    init: function () {
        telegraphicTransfer._populateCountrySelect();
        telegraphicTransfer._initBankSelect('#telegraphicTransferBeneficiaryBankSelect', function (bank) {
            telegraphicTransfer._beneficiaryBank = bank;
            telegraphicTransferSwiftCodeInput.val(bank ? bank.swiftCode : '');
            // Reveal the derived SWIFT/BIC as read-only text under the picker (value lives in the hidden input).
            if (bank && bank.swiftCode) {
                $('#telegraphicTransferSwiftDisplayValue').text(bank.swiftCode);
                toggleElementVisibility('telegraphicTransferSwiftDisplay', true);
            } else {
                toggleElementVisibility('telegraphicTransferSwiftDisplay', false);
            }
            telegraphicTransfer._prefillBeneficiaryLocation(bank);
        });
        telegraphicTransfer._initBankSelect('#telegraphicTransferIntermediaryBankSelect', function (bank) {
            if (bank && telegraphicTransfer._beneficiaryBank
                && bank.swiftCode === telegraphicTransfer._beneficiaryBank.swiftCode) {
                displayToaster('Request failed', 'Intermediary bank must differ from the beneficiary bank', 'error');
                document.querySelector('#telegraphicTransferIntermediaryBankSelect').tomselect.clear();
                return;
            }
            telegraphicTransfer._intermediaryBank = bank;
            telegraphicTransferIntermediarySwiftInput.val(bank ? bank.swiftCode : '');
            if (bank && bank.swiftCode) {
                $('#telegraphicTransferIntermediarySwiftDisplayValue').text(bank.swiftCode);
                toggleElementVisibility('telegraphicTransferIntermediarySwiftDisplay', true);
            } else {
                toggleElementVisibility('telegraphicTransferIntermediarySwiftDisplay', false);
            }
        });

        // Optional branch / sort code — collapsed by default to keep the beneficiary step short.
        $('#telegraphicTransferBankRoutingSwitch').on('change', function () {
            toggleElementVisibility('telegraphicTransferBankRoutingDiv', this.checked);
            if (!this.checked) {
                telegraphicTransferBranchCodeInput.val('');
                telegraphicTransferSortCodeInput.val('');
            }
        });

        telegraphicTransferIntermediarySwitch.on('change', function () {
            toggleElementVisibility('telegraphicTransferIntermediaryDiv', this.checked);
            if (!this.checked) {
                var ts = document.querySelector('#telegraphicTransferIntermediaryBankSelect').tomselect;
                if (ts) ts.clear();
                telegraphicTransfer._intermediaryBank = null;
                telegraphicTransferIntermediarySwiftInput.val('');
                telegraphicTransferIntermediaryIbanInput.val('');
            }
        });

        // The Amount box is denominated per the Amount Basis choice: the source account's currency
        // when fixing what is deducted, the transfer currency when fixing what the beneficiary
        // receives. Re-derive on every input that can change the answer.
        var currencyAddon = $('#tranAmountCurrencyAddon');
        var updateTelegraphicAmountCurrency = function () {
            if (telegraphicTransfer.selectedAmountBasis() === 'DEBIT_AMOUNT') {
                var account = helper.getSelectedAccount(sourceAccountInput.val());
                currencyAddon.text(account && account.currency ? account.currency : '—');
            } else {
                currencyAddon.text(telegraphicTransferDestinationCurrencyInput.val() || '—');
            }
        };
        telegraphicTransferDestinationCurrencyInput.on('change', updateTelegraphicAmountCurrency);
        $('input[name="telegraphicTransferAmountBasis"]').on('change', updateTelegraphicAmountCurrency);
        sourceAccountInput.on('change', updateTelegraphicAmountCurrency);
        var ttSourceTomSelect = sourceAccountInput[0] && sourceAccountInput[0].tomselect;
        if (ttSourceTomSelect) ttSourceTomSelect.on('change', updateTelegraphicAmountCurrency);
        updateTelegraphicAmountCurrency();   // honour the default (deduct from account) on load

        telegraphicTransferDocumentsInput.on('change', function () {
            telegraphicTransfer._addFiles(this.files);
            // allow re-selecting the same file after a remove
            this.value = '';
        });

        telegraphicTransferDocumentsList.on('click', '.telegraphic-transfer-doc-remove', function () {
            telegraphicTransfer._files.splice($(this).data('index'), 1);
            telegraphicTransfer._renderFileList();
        });

        telegraphicTransferDocumentsList.on('change', '.telegraphic-transfer-doc-type', function () {
            telegraphicTransfer._files[$(this).data('index')].documentType = $(this).val();
        });

        $('input[name="telegraphicTransferPaymentBasis"]').on('change', function () {
            telegraphicTransfer._applyPaymentBasis();
        });
        telegraphicTransfer._applyPaymentBasis();   // honour the default (advance payment) on load
    },

    selectedPaymentBasis: function () {
        return $('input[name="telegraphicTransferPaymentBasis"]:checked').val();
    },

    selectedAmountBasis: function () {
        return $('input[name="telegraphicTransferAmountBasis"]:checked').val();
    },

    /** The checked Amount Basis radio's visible label — what the summary shows. */
    selectedAmountBasisLabel: function () {
        return $('input[name="telegraphicTransferAmountBasis"]:checked')
            .siblings('.form-check-label').text().trim();
    },

    selectedPurposeOfPayment: function () {
        return $('input[name="telegraphicTransferPurpose"]:checked').val();
    },

    /** The checked Purpose radio's visible label ("Payment for goods" / "Payment for services"). */
    selectedPurposeOfPaymentLabel: function () {
        return $('input[name="telegraphicTransferPurpose"]:checked')
            .siblings('.form-check-label').text().trim();
    },

    /**
     * Show only the references the chosen basis needs, and clear what the other basis left behind —
     * a client who fills one basis, switches and submits must not send a Bill of Entry on an advance
     * payment. The server drops stale values too; this keeps the form honest about what it will send.
     * `required` moves with the visible branch: a hidden required input blocks submit with a message
     * the client cannot see.
     */
    _applyPaymentBasis: function () {
        var advance = telegraphicTransfer.selectedPaymentBasis() === 'ADVANCE_PAYMENT';

        toggleElementVisibility('telegraphicTransferAdvanceFields', advance);
        toggleElementVisibility('telegraphicTransferCreditFields', !advance);

        telegraphicTransferDeliveryPeriodInput.attr('required', advance);
        telegraphicTransferBillOfEntryNoInput.attr('required', !advance);

        if (advance) {
            telegraphicTransferBillOfEntryNoInput.val('');
        } else {
            telegraphicTransferDeliveryPeriodInput.val('');
            $('#telegraphicTransferPaymentFull').prop('checked', true);   // reset the advance-only sub-choice
        }
    },

    // Build the searchable ISO-country dropdown. Names are resolved from the alpha-2 codes via
    // Intl.DisplayNames so we don't hand-maintain a 250-row name table (falls back to the code
    // if the browser lacks the API).
    _populateCountrySelect: function () {
        var element = document.querySelector('#telegraphicTransferBeneficiaryCountry');
        if (!element || element.tomselect) return;

        var codes = ('AD AE AF AG AI AL AM AO AQ AR AS AT AU AW AX AZ BA BB BD BE BF BG BH BI BJ BL BM BN '
            + 'BO BQ BR BS BT BW BY BZ CA CC CD CF CG CH CI CK CL CM CN CO CR CU CV CW CX CY CZ DE DJ DK DM '
            + 'DO DZ EC EE EG EH ER ES ET FI FJ FK FM FO FR GA GB GD GE GF GG GH GI GL GM GN GP GQ GR GS GT '
            + 'GU GW GY HK HN HR HT HU ID IE IL IM IN IO IQ IR IS IT JE JM JO JP KE KG KH KI KM KN KP KR KW '
            + 'KY KZ LA LB LC LI LK LR LS LT LU LV LY MA MC MD ME MF MG MH MK ML MM MN MO MP MQ MR MS MT MU '
            + 'MV MW MX MY MZ NA NC NE NF NG NI NL NO NP NR NU NZ OM PA PE PF PG PH PK PL PM PN PR PS PT PW '
            + 'PY QA RE RO RS RU RW SA SB SC SD SE SG SH SI SJ SK SL SM SN SO SR SS ST SV SX SY SZ TC TD TF '
            + 'TG TH TJ TK TL TM TN TO TR TT TV TW TZ UA UG US UY UZ VA VC VE VG VI VN VU WF WS YE YT ZA ZM ZW').split(' ');
        var namer = null;
        try { namer = new Intl.DisplayNames(['en'], { type: 'region' }); } catch (e) { /* older browser */ }
        var options = codes.map(function (c) {
            return { code: c, name: (namer && namer.of(c)) || c };
        }).sort(function (a, b) { return a.name.localeCompare(b.name); });

        new TomSelect(element, {
            valueField: 'code',
            labelField: 'name',
            searchField: ['name', 'code'],
            options: options,
            maxOptions: 300,
            placeholder: 'Search country...'
        });
    },

    // Default the beneficiary's country + town from the chosen bank when the user hasn't set them.
    // The ISO country code is chars 5-6 of the BIC (BARCGB22 -> GB); the stored bank.country is a
    // display name so it can't fill the code field. Editable afterwards — the beneficiary may sit
    // in a different country than their bank.
    _prefillBeneficiaryLocation: function (bank) {
        if (!bank) return;
        var countrySelect = document.querySelector('#telegraphicTransferBeneficiaryCountry');
        if (countrySelect && countrySelect.tomselect && !countrySelect.tomselect.getValue()
            && bank.swiftCode && bank.swiftCode.length >= 6) {
            countrySelect.tomselect.setValue(bank.swiftCode.substring(4, 6).toUpperCase(), true); // silent
        }
        if (!telegraphicTransferBeneficiaryTownInput.val() && bank.city) {
            telegraphicTransferBeneficiaryTownInput.val(bank.city);
        }
    },

    _initBankSelect: function (selector, onSelect) {
        var element = document.querySelector(selector);
        if (!element) return;

        var tomSelect = new TomSelect(element, {
            valueField: 'swiftCode',
            labelField: 'bankName',
            searchField: [],   // server-side search — don't re-filter locally
            maxItems: 1,
            loadThrottle: 300,
            placeholder: 'Search bank name, SWIFT code or country...',
            load: function (query, callback) {
                var self = this;
                $.get('/api/client/international-banks', {q: query, limit: 10})
                    .done(function (banks) {
                        // Server-side search returns only matches; drop options from previous
                        // searches so stale banks don't linger (searchField:[] = no local filter).
                        // Default clearOptions() keeps the currently-selected item.
                        self.clearOptions();
                        callback(banks);
                    })
                    .fail(function () { callback(); });
            },
            render: {
                option: function (bank, escape) {
                    var location = [bank.city, bank.country].filter(Boolean).join(', ');
                    return '<div>' +
                        '<div>' + escape(bank.bankName) + '</div>' +
                        '<small class="text-muted">' + escape(bank.swiftCode) +
                        (location ? ' · ' + escape(location) : '') + '</small>' +
                        '</div>';
                },
                item: function (bank, escape) {
                    return '<div>' + escape(bank.bankName) + ' (' + escape(bank.swiftCode) + ')</div>';
                }
            }
        });

        tomSelect.on('change', function (value) {
            onSelect(value ? tomSelect.options[value] : null);
        });
    },

    _addFiles: function (fileList) {
        var allowed = ['application/pdf', 'image/jpeg', 'image/png'];
        var errors = [];

        Array.prototype.forEach.call(fileList, function (file) {
            if (telegraphicTransfer._files.length >= telegraphicTransfer._maxFiles) {
                errors.push('A maximum of ' + telegraphicTransfer._maxFiles + ' documents is allowed');
                return;
            }
            if (allowed.indexOf(file.type) === -1) {
                errors.push(file.name + ': only PDF, JPG and PNG files are accepted');
                return;
            }
            if (file.size > telegraphicTransfer._maxFileBytes) {
                errors.push(file.name + ': exceeds the 50 MB per-file limit');
                return;
            }
            var duplicate = telegraphicTransfer._files.some(function (entry) {
                return entry.file.name === file.name && entry.file.size === file.size;
            });
            if (!duplicate) {
                // Each entry pairs the file with the label the client picks for it. The label is
                // optional — an unlabelled document is still accepted.
                telegraphicTransfer._files.push({ file: file, documentType: '' });
            }
        });

        if (errors.length) {
            telegraphicTransferDocumentsError.text(errors.join('. '));
            toggleElementVisibility('telegraphicTransferDocumentsError', true);
        } else {
            toggleElementVisibility('telegraphicTransferDocumentsError', false);
        }
        telegraphicTransfer._renderFileList();
    },

    _renderFileList: function () {
        telegraphicTransferDocumentsList.empty();
        telegraphicTransfer._files.forEach(function (entry, index) {
            var item = $('<li>').addClass('list-group-item px-0 py-2');

            // File name + size + remove on one line; the type picker stacks beneath it so a long name
            // and a select never fight for width on a phone.
            var row = $('<div>').addClass('d-flex align-items-center');
            row.append($('<i>').addClass('bi-file-earmark-text me-2 text-primary'));
            row.append($('<div>').addClass('flex-grow-1 me-2')
                .append($('<span>').addClass('d-block text-break').text(entry.file.name))
                .append($('<small>').addClass('text-muted').text(formatBytes(entry.file.size))));
            row.append($('<button type="button">').addClass('btn btn-soft-danger btn-xs telegraphic-transfer-doc-remove')
                .attr('data-index', index)
                .attr('aria-label', 'Remove ' + entry.file.name)
                .append($('<i>').addClass('bi-trash')));
            item.append(row);

            // Full-size select (not form-select-sm) — this is a primary control on the step and needs a
            // comfortable touch target. Labels come from the shared helper.js list.
            var select = $('<select>').addClass('form-select mt-2 telegraphic-transfer-doc-type')
                .attr('data-index', index)
                .attr('aria-label', 'What is ' + entry.file.name + '?')
                .append($('<option>').attr('value', '').text('What is this document? (optional)'));
            TELEGRAPHIC_DOCUMENT_TYPES.forEach(function (type) {
                select.append($('<option>').attr('value', type.value).text(type.label));
            });
            select.val(entry.documentType || '');
            item.append(select);

            telegraphicTransferDocumentsList.append(item);
        });
    },

    isReady: function () {
        // Purpose of payment and amount basis are radio pairs with a checked default — always valid,
        // so they are not in the required list.
        var requiredInputs = [sourceAccountInput, telegraphicTransferDestinationCurrencyInput, telegraphicTransferSourceOfFundsInput,
            beneficiaryNameInput, destinationAccountInput, telegraphicTransferBeneficiaryCountryInput, telegraphicTransferBeneficiaryTownInput,
            telegraphicTransferStreetInput, telegraphicTransferBuildingNameInput, telegraphicTransferSuburbInput,
            telegraphicTransferInvoiceNoInput, tranAmountInput, tranConfirmationSwitch];
        // Only the chosen basis's references are asked for — the hidden branch is empty by design.
        requiredInputs.push(telegraphicTransfer.selectedPaymentBasis() === 'ADVANCE_PAYMENT'
            ? telegraphicTransferDeliveryPeriodInput
            : telegraphicTransferBillOfEntryNoInput);
        if (!areInputsValid(requiredInputs)) {
            return false;
        }
        if (!telegraphicTransferSwiftCodeInput.val()) {
            return false;
        }
        if (telegraphicTransferIntermediarySwitch.is(':checked') && !telegraphicTransferIntermediarySwiftInput.val()) {
            return false;
        }
        return telegraphicTransfer._files.length >= 1;
    },

    populateSummary: function () {
        destinationBankSpan.text(telegraphicTransfer.selectedBankName());
        $('#telegraphicTransferSwiftSummarySpan').text(telegraphicTransferSwiftCodeInput.val());
        beneficiaryNameSpan.text(beneficiaryNameInput.val());
        var countrySelectEl = document.querySelector('#telegraphicTransferBeneficiaryCountry');
        // Show the friendly country name in the summary (the field value stays the ISO code).
        var countryLabel = (countrySelectEl && countrySelectEl.tomselect && countrySelectEl.tomselect.getValue())
            ? (countrySelectEl.tomselect.options[countrySelectEl.tomselect.getValue()] || {}).name
            : telegraphicTransferBeneficiaryCountryInput.val();
        // Postal block, one line per component — mirrors the transaction-details page. Each line is
        // client-typed text, so escape before building HTML.
        $('#telegraphicTransferLocationSummarySpan').html(
            [telegraphicTransferStreetInput.val(), telegraphicTransferBuildingNameInput.val(),
                telegraphicTransferSuburbInput.val(), telegraphicTransferBeneficiaryTownInput.val(),
                countryLabel].filter(Boolean).map(escapeHtml).join('<br>'));
        $('#telegraphicTransferPurposeSummarySpan').text(telegraphicTransfer.selectedPurposeOfPaymentLabel());
        // Show the human label the client picked, not the enum value.
        $('#telegraphicTransferSourceOfFundsSummarySpan').text(
            telegraphicTransferSourceOfFundsInput.find('option:selected').text());
        // A debit-side amount shows in the source currency, so the summary must still name the
        // wire's own currency — without this row the transfer currency appears nowhere.
        $('#telegraphicTransferCurrencySummarySpan').text(telegraphicTransferDestinationCurrencyInput.val());
        $('#telegraphicTransferAmountBasisSummarySpan').text(telegraphicTransfer.selectedAmountBasisLabel());
        var advance = telegraphicTransfer.selectedPaymentBasis() === 'ADVANCE_PAYMENT';
        $('#telegraphicTransferChargeSummarySpan').text(
            [$('input[name="telegraphicTransferChargeType"]:checked').val(),
                advance ? 'Advance payment' : 'Credit terms',
                // The full/part split exists on advance payments only.
                advance ? ($('input[name="telegraphicTransferPaymentType"]:checked').val() === 'PART'
                    ? 'Part payment' : 'Full payment') : null].filter(Boolean).join(' · '));
        $('#telegraphicTransferReferencesSummarySpan').text(
            [telegraphicTransferInvoiceNoInput.val(),
                advance
                    ? (telegraphicTransferDeliveryPeriodInput.val() ? telegraphicTransferDeliveryPeriodInput.val() + ' days' : null)
                    : telegraphicTransferBillOfEntryNoInput.val()].filter(Boolean).join(' · '));
        $('#telegraphicTransferDocsSummarySpan').text(telegraphicTransfer._files.length + ' document'
            + (telegraphicTransfer._files.length === 1 ? '' : 's'));

        if (telegraphicTransfer._intermediaryBank) {
            $('#telegraphicTransferIntermediarySummarySpan').text(telegraphicTransfer._intermediaryBank.bankName
                + ' (' + telegraphicTransfer._intermediaryBank.swiftCode + ')');
            toggleElementVisibility('telegraphicTransferIntermediarySummaryDiv', true);
        } else {
            toggleElementVisibility('telegraphicTransferIntermediarySummaryDiv', false);
        }
    },

    selectedBankName: function () {
        return telegraphicTransfer._beneficiaryBank ? telegraphicTransfer._beneficiaryBank.bankName : '';
    },

    getTelegraphicTransferRequest: function () {
        var intermediarySelected = telegraphicTransferIntermediarySwitch.is(':checked') && telegraphicTransfer._intermediaryBank;
        return {
            beneficiaryCountry: telegraphicTransferBeneficiaryCountryInput.val(),
            beneficiaryTown: telegraphicTransferBeneficiaryTownInput.val(),
            beneficiaryStreet: telegraphicTransferStreetInput.val(),
            beneficiaryBuildingName: telegraphicTransferBuildingNameInput.val(),
            beneficiarySuburb: telegraphicTransferSuburbInput.val(),
            branchCode: telegraphicTransferBranchCodeInput.val() || null,
            sortCode: telegraphicTransferSortCodeInput.val() || null,
            purposeOfPayment: telegraphicTransfer.selectedPurposeOfPayment(),
            purposeCode: telegraphicTransferPurposeCodeInput.length ? (telegraphicTransferPurposeCodeInput.val() || null) : null,
            chargeType: $('input[name="telegraphicTransferChargeType"]:checked').val(),
            // Send only the chosen basis's references — the other branch is hidden, and its inputs are
            // cleared on switch, but be explicit so a stale value can never reach International Banking.
            paymentBasis: telegraphicTransfer.selectedPaymentBasis(),
            paymentType: telegraphicTransfer.selectedPaymentBasis() === 'ADVANCE_PAYMENT'
                ? $('input[name="telegraphicTransferPaymentType"]:checked').val() : null,
            invoiceNo: telegraphicTransferInvoiceNoInput.val() || null,
            billOfEntryNo: telegraphicTransfer.selectedPaymentBasis() === 'CREDIT_TERMS'
                ? (telegraphicTransferBillOfEntryNoInput.val() || null) : null,
            deliveryPeriodDays: telegraphicTransfer.selectedPaymentBasis() === 'ADVANCE_PAYMENT'
                && telegraphicTransferDeliveryPeriodInput.val()
                ? parseInt(telegraphicTransferDeliveryPeriodInput.val(), 10) : null,
            destinationCurrency: telegraphicTransferDestinationCurrencyInput.val(),
            sourceOfFunds: telegraphicTransferSourceOfFundsInput.val() || null,
            amountBasis: telegraphicTransfer.selectedAmountBasis(),
            beneficiaryBankCountry: telegraphicTransfer._beneficiaryBank ? telegraphicTransfer._beneficiaryBank.country : null,
            hasIntermediaryBank: !!intermediarySelected,
            intermediaryBankName: intermediarySelected ? telegraphicTransfer._intermediaryBank.bankName : null,
            intermediaryBankSwiftCode: intermediarySelected ? telegraphicTransfer._intermediaryBank.swiftCode : null,
            intermediaryBankIban: intermediarySelected ? (telegraphicTransferIntermediaryIbanInput.val() || null) : null,
            intermediaryBankCountry: intermediarySelected ? (telegraphicTransfer._intermediaryBank.country || null) : null
        };
    },

    /** Sequentially chunk-uploads every selected document; resolves to [{sessionId, fingerprint}]. */
    uploadDocuments: function () {
        var staged = [];
        var total = telegraphicTransfer._files.length;

        return telegraphicTransfer._files.reduce(function (chain, entry, index) {
            return chain.then(function () {
                return uploadAttachment(entry.file, 'TRANSACTION', null, 'TELEGRAPHIC_TRANSFER_SUPPORTING', {
                    deferComplete: true,
                    // The category stays TELEGRAPHIC_TRANSFER_SUPPORTING — it drives the upload policy and
                    // the back-office access gate. The client's label rides alongside it.
                    documentType: entry.documentType || null,
                    onProgress: function (percent) {
                        authSpinnerText.text('Uploading document ' + (index + 1) + ' of ' + total
                            + ' — ' + Math.round(percent) + '%');
                    }
                }).then(function (result) {
                    staged.push(result);
                });
            });
        }, Promise.resolve()).then(function () {
            authSpinnerText.text('');
            return staged;
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeComponents();
});
