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
    },
    initializeComponents: () => {
        HSBsDropdown.init();
        HSCore.components.HSTomSelect.init('.js-select')
        new HSStepForm('.js-step-form', {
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
                toggleElementsVisibility(['tranAlertDiv', 'tranSummaryContinueBtn', 'tranConfirmationSwitchDiv', 'saveAsBeneficiaryDiv', 'beneficiaryAliasDiv']);
                saveAsBeneficiarySwitch.prop('checked', false);
                beneficiaryAliasInput.val('').attr('required', false);
                toggleElementVisibility('authSpinnerDiv', true);
                manageElementClass(authSpinnerText, 'text-primary', true);
                manageElementClass(authSpinnerText, 'text-danger');
                authSpinnerText.text("");
                helper.scrollToTop();
            }
        });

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
        let URL = '/api/client/transaction/initiate';
        let httpMethod = 'POST';
        const tranRequest = helper.getTransactionRequest();

        if (!isNullOrUndefined(tranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(tranRequest),
                success: function (response) {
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
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        tranReferenceHeader.text(`Reference: ${response.reference}`);
                        tranResponseMessageHeader.text("Your transfer was successful!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranProofOfPaymentParagraph', 'tranReferenceHeader', 'tranSuccessImageDiv'], true);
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
            case 'RTGS':
                destinationBankSpan.text(destinationBankInput.find('option:selected').text());
                beneficiaryNameSpan.text(beneficiaryNameInput.val());
                toggleElementsVisibility(['tranConfirmationSwitchDiv', 'tranSummaryContinueBtn'], true);
        }

        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());
        sourceAccountSpan.text(selectedAccount.mask);
        destinationAccountSpan.text(destinationAccountInput.val());
        narrationSpan.text(tranNarrationInput.val());
        currencySpan.text(selectedAccount.currency);
        amountSpan.text(formatAmount(tranAmountInput.val()));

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
            case 'RTGS':
                return areInputsValid([sourceAccountInput, destinationBankInput, destinationAccountInput, beneficiaryNameInput, tranNarrationInput,
                    tranAmountInput, tranConfirmationSwitch]);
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

        if (transferType === 'RTGS') {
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

        if (transferType === 'RTGS') {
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

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeComponents();
});
