let authorizationModal, rejectRequestModal, confirmationDialog;
let approveRequestForm, rejectRequestForm;
let initiateAuthorizationBtn, cancelBtn, rejectSubmitBtn, authorizeBtn, confirmBtn;
let rejectionMessageInput;
let actionIdHiddenInput, tokenReferenceHiddenInput, authCodeInput;
let authSpinnerDiv, authSpinnerText, authReferenceDisplayDiv, authInputDisplayDiv, authProcessingDisplayDiv;
let noAuthDisplayDiv, authInputTextDiv, authInputText, responseDisplayDiv, processingDisplayDiv;
let successImageDiv, errorImageDiv, responseMessageHeader, authFooter, deliveryChannelSpan, verificationCodeSpan;
let rejectCloseBtn, confirmCloseBtn;
let approverRecourseTermsCheck;

// Authorize unlocks only when approval initiation succeeded AND the approver
// has accepted the recourse terms — both reset every time the modal opens.
let approvalInitiated = false;

const setup = {
    bindUI: () => {
        authorizationModal = $('#authorizationModal');
        rejectRequestModal = $('#rejectRequestModal');
        confirmationDialog = $('#confirmationDialog');
        approveRequestForm = $('#approveRequestForm');
        rejectRequestForm = $('#rejectRequestForm');
        initiateAuthorizationBtn = $('#initiateAuthorizationBtn');
        cancelBtn = $('#cancelBtn');
        rejectSubmitBtn = $('#rejectSubmitBtn');
        authorizeBtn = $('#authorizeBtn');
        confirmBtn = $('#confirmBtn');
        rejectionMessageInput = $('#rejectionMessageInput');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        authCodeInput = $('#authCodeInput');
        authSpinnerDiv = $('#authSpinnerDiv');
        authSpinnerText = $('#authSpinnerText');
        authReferenceDisplayDiv = $('#authReferenceDisplayDiv');
        authInputDisplayDiv = $('#authInputDisplayDiv');
        authProcessingDisplayDiv = $('#authProcessingDisplayDiv');
        noAuthDisplayDiv = $('#noAuthDisplayDiv');
        authInputTextDiv = $('#authInputTextDiv');
        authInputText = $('#authInputText');
        responseDisplayDiv = $('#responseDisplayDiv');
        processingDisplayDiv = $('#processingDisplayDiv');
        successImageDiv = $('#successImageDiv');
        errorImageDiv = $('#errorImageDiv');
        responseMessageHeader = $('#responseMessageHeader');
        authFooter = $('#authFooter');
        deliveryChannelSpan = $('#deliveryChannelSpan');
        verificationCodeSpan = $('#verificationCodeSpan');
        rejectCloseBtn = rejectRequestModal.find('[data-bs-dismiss="modal"]');
        confirmCloseBtn = confirmationDialog.find('[data-bs-dismiss="modal"]');
        approverRecourseTermsCheck = $('#approverRecourseTermsCheck');
    },
    bindEvents: () => {
        initiateAuthorizationBtn.click(function () {
            events.initiateApproval();
        });

        cancelBtn.click(function () {
            confirmationPrompt(events.cancelInvoice, 'Cancel Invoice',
                'Cancelling withdraws this invoice from discounting and frees the facility it was holding. '
                + 'You can resubmit it as a new invoice later.');
        });

        rejectRequestForm.submit(function (event) {
            event.preventDefault();
            if (event.target.checkValidity()) {
                events.rejectInvoice();
            } else {
                $(this).addClass('was-validated');
            }
        });

        approveRequestForm.submit(function (event) {
            event.preventDefault();
            events.approveInvoice();
        });

        approverRecourseTermsCheck.change(function () {
            helper.updateAuthorizeState();
        });

        $('.resendTokenBtn').click(function () {
            events.resendToken(false);
        });

        $('.resendTokenAlternateChannelBtn').click(function () {
            events.resendToken(true);
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    }
};

const events = {
    initiateApproval: () => {
        authorizationModal.modal('show');
        helper.resetAuthModal();
        authSpinnerText.text('Initiating approval...');

        $.ajax({
            url: '/api/client/invoice-discounting/initiate/approval',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: invoiceId}),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    actionIdHiddenInput.val(response.actionId);
                    tokenReferenceHiddenInput.val(response.reference);

                    toggleElementVisibility('authProcessingDisplayDiv');
                    approvalInitiated = true;
                    helper.updateAuthorizeState();

                    if (response.twoFactorAuthEnabled) {
                        verificationCodeSpan.text(response.reference);
                        deliveryChannelSpan.text(response.deliveryChannel || 'email');
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                    } else {
                        toggleElementVisibility('noAuthDisplayDiv', true);
                    }
                } else {
                    helper.showError(response.responseDescription || 'Failed to initiate approval');
                }
            },
            error: function (xhr) {
                helper.showError(getSafeErrorMessage(xhr, 'Failed to initiate approval'));
            }
        });
    },

    approveInvoice: () => {
        const authCode = authCodeInput.val();
        disableFormSubmit(true, authorizeBtn);
        toggleElementVisibility('authSpinnerDiv', true);
        authSpinnerText.text('Processing approval...');
        toggleElementsVisibility(['authInputDisplayDiv', 'authReferenceDisplayDiv', 'noAuthDisplayDiv']);

        $.ajax({
            url: '/api/client/invoice-discounting/approve',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                resourceId: invoiceId,
                actionId: actionIdHiddenInput.val(),
                token: authCode,
                reference: tokenReferenceHiddenInput.val(),
                recourseTermsAccepted: approverRecourseTermsCheck.prop('checked')
            }),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    helper.showSuccess('Invoice has been approved successfully');
                    reloadPage();
                } else if (response.responseCode === '003') {
                    // the FINAL approval: the invoice now rests with the debtor for confirmation
                    helper.showSuccess('Invoice approved and sent to the debtor for confirmation');
                    reloadPage();
                } else if (response.responseCode === '01') {
                    helper.showSuccess(response.responseDescription || 'Invoice partially approved');
                    reloadPage();
                } else {
                    helper.showError(response.responseDescription || 'Failed to approve invoice');
                    disableFormSubmit(false, authorizeBtn);
                }
            },
            error: function (xhr) {
                helper.showError(getSafeErrorMessage(xhr, 'Failed to approve invoice'));
                disableFormSubmit(false, authorizeBtn);
            }
        });
    },

    rejectInvoice: () => {
        disableFormSubmit(true, rejectSubmitBtn);
        disableFormSubmit(true, rejectCloseBtn);

        $.ajax({
            url: '/api/client/invoice-discounting/reject',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                requestId: invoiceId,
                message: rejectionMessageInput.val()
            }),
            success: function (response) {
                rejectRequestModal.modal('hide');
                if (response.responseCode === '02' || response.status === 'REJECTED') {
                    displayToaster('Invoice Rejected', 'Invoice has been rejected', 'success');
                    reloadPage();
                } else {
                    displayToaster('Request failed', response.responseDescription || 'Failed to reject invoice', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to reject invoice'), 'error');
            },
            complete: function () {
                disableFormSubmit(false, rejectSubmitBtn);
                disableFormSubmit(false, rejectCloseBtn);
            }
        });
    },

    cancelInvoice: () => {
        $.ajax({
            url: '/api/client/invoice-discounting/cancel',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: invoiceId}),
            success: function (response) {
                if (response.status === 'CANCELLED') {
                    displayToaster('Invoice Cancelled', 'Invoice has been cancelled', 'success');
                    reloadPage();
                } else {
                    displayToaster('Request failed', response.responseDescription || 'Failed to cancel invoice', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to cancel invoice'), 'error');
            }
        });
    },

    resendToken: (useAlternateChannel) => {
        const url = useAlternateChannel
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
};

const helper = {
    resetAuthModal: () => {
        toggleElementVisibility('authSpinnerDiv', true);
        authSpinnerText.text('');
        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv',
            'noAuthDisplayDiv', 'authInputTextDiv', 'responseDisplayDiv', 'successImageDiv']);
        toggleElementsVisibility(['processingDisplayDiv', 'recourseTermsDisplayDiv'], true);
        toggleElementVisibility('errorImageDiv', true);
        toggleElementsVisibility(['authFooter', 'authorizeBtn'], true);
        authorizeBtn.prop('disabled', true);
        approvalInitiated = false;
        approverRecourseTermsCheck.prop('checked', false);
        $('.code-input').val('');
        authCodeInput.val('');
    },

    updateAuthorizeState: () => {
        authorizeBtn.prop('disabled',
            !(approvalInitiated && approverRecourseTermsCheck.prop('checked')));
    },

    updateAuthCode: () => {
        let code = '';
        $('.code-input').each(function () {
            code += $(this).val();
        });
        authCodeInput.val(code);

        if (code.length === 6) {
            authorizeBtn.prop('disabled', false);
        }
    },

    showSuccess: (message) => {
        toggleElementVisibility('processingDisplayDiv');
        toggleElementVisibility('responseDisplayDiv', true);
        toggleElementVisibility('successImageDiv', true);
        toggleElementVisibility('errorImageDiv');
        responseMessageHeader.text(message);
        toggleElementVisibility('authFooter');
    },

    showError: (message) => {
        toggleElementVisibility('authSpinnerDiv');
        manageElementClass(authSpinnerText, 'text-primary');
        manageElementClass(authSpinnerText, 'text-danger', true);
        authSpinnerText.text(message);
        toggleElementVisibility('authSpinnerText', true);
        // A refusal before approval even starts (the initiator approving their own invoice, an
        // action that is no longer pending) leaves nothing to accept: keep the recourse terms and
        // the Authorize button out of a dialog that has just said no.
        if (!approvalInitiated) {
            toggleElementVisibility('recourseTermsDisplayDiv');
            toggleElementVisibility('authorizeBtn');
        }
    },

    loadAttachments: () => {
        $.ajax({
            type: 'GET',
            url: '/api/client/attachments?ownerType=INVOICE&ownerId=' + invoiceId,
            success: function (response) {
                helper.renderAttachments(response || []);
            },
            error: function (xhr) {
                displayToaster('Request failed',
                    getSafeErrorMessage(xhr, 'Failed to load supporting documents'), 'error');
            }
        });
    },

    renderAttachments: (attachments) => {
        var list = $('#attachmentsList');
        list.empty();
        if (!attachments.length) {
            toggleElementVisibility('attachmentsEmpty', true);
            return;
        }
        toggleElementVisibility('attachmentsEmpty');
        // compact one row per document — a file icon, the (truncated) name + meta, and small
        // icon-only Preview/Download actions. Stays tidy even with the maximum of 5 documents.
        attachments.forEach(function (a, idx) {
            var preview  = '/api/client/attachments/' + a.id + '/download?preview=true';
            var download = '/api/client/attachments/' + a.id + '/download';
            var icon     = a.contentType === 'application/pdf'
                ? 'bi-file-earmark-pdf-fill text-danger'
                : 'bi-file-earmark-image text-primary';
            var size     = formatBytes(a.sizeBytes);
            // jQuery .text() escapes the filename to prevent XSS via originalFileName.
            var nameSpan = $('<span class="d-block text-dark text-truncate"></span>')
                .text(a.originalFileName).attr('title', a.originalFileName);
            var details  = $('<div class="flex-grow-1 text-truncate mx-2" style="min-width:0;"></div>')
                .append(nameSpan)
                .append($('<small class="text-muted"></small>').text(humaniseContentType(a.contentType) + ' · ' + size));
            var rowClass = 'd-flex align-items-center py-2' + (idx < attachments.length - 1 ? ' border-bottom' : '');
            var row = $('<div class="' + rowClass + '"></div>')
                .append('<i class="' + icon + ' fs-3 flex-shrink-0"></i>')
                .append(details)
                .append('<a class="btn btn-ghost-info btn-icon btn-sm flex-shrink-0 me-1" title="Preview" aria-label="Preview document" target="_blank" href="' + preview + '"><i class="bi-eye"></i></a>')
                .append('<a class="btn btn-ghost-success btn-icon btn-sm flex-shrink-0" title="Download" aria-label="Download document" href="' + download + '"><i class="bi-download"></i></a>');
            list.append(row);
        });
    }
};

function formatBytes(bytes) {
    if (!bytes) return '0 B';
    var units = ['B', 'KB', 'MB', 'GB'];
    var i = 0;
    while (bytes >= 1024 && i < units.length - 1) { bytes /= 1024; i++; }
    return bytes.toFixed(i === 0 ? 0 : 1) + ' ' + units[i];
}

// show a friendly file type rather than the raw MIME (mirrors the back-office details page)
function humaniseContentType(ct) {
    switch (ct) {
        case 'application/pdf': return 'PDF';
        case 'image/jpeg':      return 'JPEG';
        case 'image/png':       return 'PNG';
        default:                return ct;
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.bindEvents();
    setup.initializeComponents();
    initializeCsrf();
    initializeOtpEvents();
    helper.loadAttachments();
});
