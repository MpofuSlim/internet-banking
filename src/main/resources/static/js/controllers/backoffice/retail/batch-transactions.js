/**
 * Back Office Batch Transactions Controller
 * Handles batch payment details and approval workflow.
 */
let approveBatchForm, rejectBatchForm, batchAuthorizationModal
let twoStepCodeInput1, authCodeInput, actionIdHiddenInput, tokenReferenceHiddenInput, rejectionMessageInput;
let authSpinnerText, verificationCodeSpan, authInputText, tranResponseMessageHeader;
let authHeader, deliveryChannelSpan;

const setup = {
    bindUI: () => {
        rejectBatchForm = $('#rejectBatchForm');
        approveBatchForm = $('#approveBatchForm');
        rejectionMessageInput = $('#rejectionMessageInput');
        batchAuthorizationModal = $('#batchAuthorizationModal');
        verificationCodeSpan = $('#verificationCodeSpan');
        authSpinnerText = $('#authSpinnerText');
        authInputText = $('#authInputText');
        authCodeInput = $('#authCodeInput');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        tranResponseMessageHeader = $('#tranResponseMessageHeader');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        authHeader = $('#authHeader');
    },
    loadData: () => {
        events.loadTableData();
    },
    onClickEvents: () => {
        $(document).on('click', '.cancelTranBtn', function () {
            confirmationPrompt(events.cancelBatch, 'Cancel Batch');
        });

        $(document).on('click', '.resentTokenBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken(false);
        });

        $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
            authSpinnerText.text("Processing...");
            $('.code-input').val('');
            helper.resetAuthInputHelperText();
            manageElementClass(authSpinnerText, 'text-danger');
            manageElementClass(authSpinnerText, 'text-primary', true);
            toggleElementsVisibility(['authProcessingDisplayDiv', 'authSpinnerDiv'], true);
            events.resendAuthToken(true);
        });

        $(document).on('click', '.initiateBatchAuthorizationBtn', function () {
            events.initiateBatchAproval();
            batchAuthorizationModal.modal('show');
        });

        $(document).on('click', '.downloadSummaryReportBtn', function () {
            events.downloadSummaryReport();
        });

        $(document).on('click', '.downloadFailedReportBtn', function () {
            events.downloadFailedReport();
        });

        $(document).on('click', '.downloadDetailedReportBtn', function () {
            events.downloadDetailedReport();
        });

        $(document).on('click', '.downloadBatchEntriesBtn', function () {
            events.downloadBatchEntries();
        });
    },
    onFormSubmit: () => {
        approveBatchForm.submit(function (ev) {
                if (isElementVisible('authReferenceDisplayDiv') && isElementVisible('authInputDisplayDiv')) {
                    if (ev.target.checkValidity()) {
                        ev.preventDefault();
                        helper.resetAuthInputHelperText();
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
                        toggleElementVisibility('authProcessingDisplayDiv', true);
                        events.approveBatch();

                    } else {
                        authInputText.text("Enter complete verification code");
                        toggleElementVisibility('authInputTextDiv', true);
                    }
                } else {
                    toggleElementsVisibility(['noAuthDisplayDiv']);
                    toggleElementVisibility('authProcessingDisplayDiv', true);
                    events.approveBatch();
                }
            }
        );
        rejectBatchForm.submit(function (ev) {
            ev.preventDefault();

            if (ev.target.checkValidity()) {
                events.rejectBatch();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        batchAuthorizationModal.on('hidden.bs.modal', function (e) {
            authHeader.text("Processing Request");
            authInputText.text("");
            $('.code-input').val('');
            toggleElementVisibility('authInputTextDiv');
            toggleProperty('authorizeBatchBtn', 'disabled', 'disabled', true);
            toggleElementVisibility('authProcessingDisplayDiv', true);
            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
            toggleElementVisibility('authSpinnerDiv', true);
            manageElementClass(authSpinnerText, 'text-primary', true);
            manageElementClass(authSpinnerText, 'text-danger');
            authSpinnerText.text("Processing...");
        })
    },
    initializeUtils: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });
    }
}

const events = {
    loadTableData: () => {
        $.ajax({
            type: "GET",
            url: `/api/back-office/batch/${batchId}/transactions`,
            success: function (response) {
                if (!isNullOrUndefined(response)) {
                    const columns = [
                        {
                            "data": "created",
                            render: function (data, type, row) {
                                if (type === "sort" || type === "type") {
                                    return data;
                                }
                                return moment(data).format("DD MMM YYYY HH:mm");
                            }
                        },
                        {
                            "data": "type",
                            fnCreatedCell: function (nTd, sData, oData) {
                                $(nTd).html(formatTransactionType(oData.extendedType, oData.type));
                            }
                        }
                    ];

                    if (isMultiSourceBatch) {
                        columns.push({
                            "data": "sourceAccount",
                            fnCreatedCell: function (nTd, sData, oData) {
                                let display = oData.sourceAccount || 'N/A';
                                if (!isNullOrUndefined(oData.sourceAccountName)) {
                                    display += ` - ${truncateString(oData.sourceAccountName, 10)}`;
                                }
                                let html = escapeHtml(display);
                                // GL rows carry an explicit branch code; ordinary accounts leave it blank
                                if (!isNullOrUndefined(oData.sourceAccountBranch) && oData.sourceAccountBranch !== '') {
                                    html += `<small class="d-block text-muted">Branch ${escapeHtml(oData.sourceAccountBranch)}</small>`;
                                }
                                $(nTd).html(html);
                            }
                        });
                    }

                    columns.push(
                        {
                            "data": "beneficiaryAccount",
                            fnCreatedCell: function (nTd, sData, oData) {
                                let displayAccount = !isNullOrUndefined(oData.beneficiaryMsisdn) ? oData.beneficiaryMsisdn : oData.beneficiaryAccount
                                let html = !isNullOrUndefined(oData.beneficiaryName)
                                    ? `${escapeHtml(displayAccount)} - ${escapeHtml(truncateString(oData.beneficiaryName, 10))}`
                                    : escapeHtml(displayAccount);
                                // GL rows carry an explicit branch code; ordinary accounts leave it blank
                                if (!isNullOrUndefined(oData.beneficiaryAccountBranch) && oData.beneficiaryAccountBranch !== '') {
                                    html += `<small class="d-block text-muted">Branch ${escapeHtml(oData.beneficiaryAccountBranch)}</small>`;
                                }
                                $(nTd).html(html);
                            }
                        },
                        {
                            "data": "amount",
                            fnCreatedCell: function (nTd, sData, oData) {
                                $(nTd).html(formatAmount(oData.amount, oData.currency));
                            }
                        },
                        {
                            "data": "narration",
                            fnCreatedCell: function (nTd, sData, oData) {
                                $(nTd).html(escapeHtml(truncateString(oData.narration, 8)));
                            }
                        },
                        {
                            "data": "status",
                            fnCreatedCell: function (nTd, sData, oData) {
                                $(nTd).html(getTranDisplayBadge(oData.status, oData.status, oData.responseCode));
                            }
                        },
                        {
                            "data": "id",
                            fnCreatedCell: function (nTd, sData, oData) {
                                $(nTd).html("<a class='btn btn-white btn-sm'" +
                                    " href='/back-office/transactions/" + oData.id + "'><i" +
                                    " class='bi-eye'></i> View</a>");
                            }
                        }
                    );

                    const customOptions = {
                        data: response,
                        pagination: "datatablePagination",
                        "columnDefs": [{
                            "targets": [isMultiSourceBatch ? 7 : 6],
                            "orderable": false
                        }],
                        "info": {
                            "totalQty": "#datatableWithPaginationInfoTotalQty"
                        },
                        columns: columns
                    };
                    const dataTableOptions = $.extend(true, {}, getDefaultDatatableOptions(), customOptions);
                    HSCore.components.HSDatatables.init($('#batchTransactionDataTable'), dataTableOptions);
                } else {
                    HSCore.components.HSDatatables.init($('#batchTransactionDataTable'), {});
                }
            },
            error: function (response) {
                HSCore.components.HSDatatables.init($('#batchTransactionDataTable'), {});
            }
        });
    },
    initiateBatchAproval: () => {
        let URL = '/api/back-office/batch/initiate/approval';
        let httpMethod = 'POST';
        const tranRequest = helper.getActionRequest();

        if (!isNullOrUndefined(tranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(tranRequest),
                beforeSend: function (msg) {
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);

                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('authorizeBatchBtn', 'disabled');

                        if (response.twoFactorAuthEnabled) {
                            authHeader.text("2-Step Batch Authorization");
                            verificationCodeSpan.text(response.reference);
                            deliveryChannelSpan.text(response.deliveryChannel);
                            $('.resentTokenBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'email' : 'sms'}`);
                            $('.resentTokenAlternateChannelBtn').text(`Resend a new code on ${response.deliveryChannel === 'email' ? 'sms' : 'email'}`);
                            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                            twoStepCodeInput1.focus();
                        } else {
                            authHeader.text("Batch Authorization");
                            toggleElementsVisibility(['noAuthDisplayDiv'], true);
                        }
                    } else {
                        authHeader.text("Failed to initiate request");
                        toggleElementVisibility('authSpinnerDiv');
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (xhr) {
                    authHeader.text("Failed to initiate request");
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    const message = getSafeErrorMessage(xhr, 'Failed to initiate approval.');
                    authSpinnerText.text(message);
                }
            });
        }
    },
    resendAuthToken: (useAlternateChannel) => {
        let URL = '/api/back-office/batch/resendToken';

        if (useAlternateChannel) {
            URL = '/api/back-office/batch/resendToken/alternateChannel';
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
                    toggleProperty('transferFinishBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel);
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
                    const message = getSafeErrorMessage(xhr, 'Failed to resend code.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (response) {
                    toggleProperty('transferFinishBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                    twoStepCodeInput1.focus();
                }
            });
        }
    },
    approveBatch: () => {
        let URL = '/api/back-office/batch/approve';
        let httpMethod = 'POST';
        const approveBatchRequest = helper.getBatchApprovalRequest();

        if (!isNullOrUndefined(approveBatchRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(approveBatchRequest),
                beforeSend: function (msg) {
                    toggleProperty('authorizeBatchBtn', 'disabled', 'disabled', true);
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        toggleElementVisibility('authorizeBatchBtn');
                        tranResponseMessageHeader.text("Your batch is approved and now scheduled for processing!")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                        reloadPage();
                    } else if (isResponseCode(response, '01')) {
                        toggleElementVisibility('authorizeBatchBtn');
                        tranResponseMessageHeader.text("Your batch is partially approved")
                        toggleElementsVisibility(['tranResponseDisplayDiv', 'tranSuccessImageDiv'], true);
                        toggleElementsVisibility(['tranProcessingDisplayDiv', 'tranErrorImageDiv']);
                        reloadPage();
                    } else {
                        // Business failure (e.g. invalid token): keep the user on the verification
                        // screen with an inline error so they can re-enter the code. No reloadPage()
                        // here — reloading would discard the message. Mirrors the network-error path below.
                        helper.resetAuthInputTextBox();
                        authInputText.text(`Request failed: ${response.responseDescription}`);
                        manageElementClass(authInputText, 'text-danger', true);
                        toggleProperty('authorizeBatchBtn', 'disabled');
                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
                    }
                },
                error: function (xhr) {
                    helper.resetAuthInputTextBox();
                    const message = getSafeErrorMessage(xhr, 'Batch approval failed.');
                    authInputText.text(message);
                    manageElementClass(authInputText, 'text-danger', true);
                    toggleProperty('authorizeBatchBtn', 'disabled');
                    toggleElementVisibility('authProcessingDisplayDiv');
                    toggleElementsVisibility(['authInputDisplayDiv', 'authInputTextDiv', 'authReferenceDisplayDiv'], true);
                }
            });
        }
    },
    cancelBatch: () => {
        let URL = '/api/back-office/batch/cancel';
        let httpMethod = 'POST';
        const successNote = 'Batch was successfully cancelled';
        const cancelBatchRequest = helper.getActionRequest();

        if (!isNullOrUndefined(cancelBatchRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(cancelBatchRequest),
                beforeSend: function () {
                },
                success: function () {
                    displayToaster('Request processed', successNote, 'success');
                    reloadPage();
                },
                error: function (xhr) {
                    const message = getSafeErrorMessage(xhr, 'Failed to cancel batch.');
                    displayToaster('Request failed', message, 'error');
                },
                complete: function (data) {
                }
            });
        }
    },
    rejectBatch: () => {
        let URL = '/api/back-office/batch/reject';
        let httpMethod = 'POST';
        const rejectBatchRequest = helper.getBatchRejectionRequest();

        if (!isNullOrUndefined(rejectBatchRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(rejectBatchRequest),
                beforeSend: function () {
                    $('#rejectBatchModal').modal('hide');
                },
                success: function (response) {
                    if (isResponseCode(response, '02')) {
                        displayToaster('Request processed', response.responseDescription, 'success');
                        reloadPage();
                    } else {
                        displayToaster('Request failed', response.responseDescription, 'error');
                    }
                },
                error: function () {
                    displayToaster('Request failed', 'Error processing request', 'error');
                },
                complete: function (data) {
                }
            });
        }
    },
    downloadSummaryReport: () => {
        let url = `/api/back-office/batch/${batchId}/report/summary`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    downloadFailedReport: () => {
        let url = `/api/back-office/batch/${batchId}/report/failed`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    downloadDetailedReport: () => {
        let url = `/api/back-office/batch/${batchId}/report/detailed`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    downloadBatchEntries: () => {
        let url = `/api/back-office/batch/${batchId}/report/entries`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    }
}

const helper = {
    getActionRequest: () => {
        return {
            requestId: batchId
        }
    },
    getResendAuthTokenRequest: () => {
        return {
            actionId: actionIdHiddenInput.val(),
            reference: tokenReferenceHiddenInput.val()
        }
    },
    getBatchApprovalRequest: () => {
        return {
            reference: tokenReferenceHiddenInput.val(),
            actionId: actionIdHiddenInput.val(),
            token: authCodeInput.val()
        }
    },
    getBatchRejectionRequest: () => {
        return {
            requestId: batchId,
            message: rejectionMessageInput.val(),
        }
    },
    resetAuthInputHelperText: () => {
        authInputText.text("");
        authSpinnerText.text("");
        toggleElementsVisibility(['authInputTextDiv', 'authSpinnerText']);
    },
    resetAuthInputTextBox: () => {
        $('.code-input').val('');
    }
}

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.modalEvents();
    setup.onFormSubmit();
    initializeOtpEvents();
    setup.onClickEvents();
    setup.initializeUtils();
    setup.loadData();
});
