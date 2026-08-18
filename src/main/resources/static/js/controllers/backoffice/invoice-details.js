/**
 * Back Office Invoice Details - Review, Approve, Reject Handlers
 */

let reviewForm, reviewModal, reviewSubmitBtn, reviewCancelBtn;
let approvedAmountInput, adjustmentReasonInput;
let approveBtn;
let rejectForm, rejectModal, rejectSubmitBtn, rejectCancelBtn, rejectReasonInput;
let holdForm, holdModal, holdSubmitBtn, holdCancelBtn, holdReasonInput;
let releaseHoldBtn;

const setup = {
    bindUI: () => {
        reviewForm = $('#reviewForm');
        reviewModal = $('#reviewModal');
        reviewSubmitBtn = $('#reviewSubmitBtn');
        reviewCancelBtn = $('#reviewCancelBtn');
        approvedAmountInput = $('#approvedAmountInput');
        adjustmentReasonInput = $('#adjustmentReasonInput');
        approveBtn = $('#approveBtn');
        rejectForm = $('#rejectForm');
        rejectModal = $('#rejectModal');
        rejectSubmitBtn = $('#rejectSubmitBtn');
        rejectCancelBtn = $('#rejectCancelBtn');
        rejectReasonInput = $('#rejectReasonInput');
        holdForm = $('#holdForm');
        holdModal = $('#holdModal');
        holdSubmitBtn = $('#holdSubmitBtn');
        holdCancelBtn = $('#holdCancelBtn');
        holdReasonInput = $('#holdReasonInput');
        releaseHoldBtn = $('#releaseHoldBtn');
    },
    bindEvents: () => {
        reviewForm.on('submit', function (e) {
            e.preventDefault();

            if (!helper.validateReviewForm()) return;

            if (e.target.checkValidity()) {
                events.submitReview();
            } else {
                $(this).addClass('was-validated');
            }
        });

        approveBtn.on('click', function () {
            const amountSuffix = approvedAmountDisplay ? ' of ' + approvedAmountDisplay : '';
            confirmationPrompt(events.approveInvoice, 'Confirm Approval',
                'This invoice was approved by a reviewer. Confirm to finalise the bank approval' + amountSuffix + '.');
        });

        rejectForm.on('submit', function (e) {
            e.preventDefault();
            if (e.target.checkValidity()) {
                events.rejectInvoice();
            } else {
                $(this).addClass('was-validated');
            }
        });

        holdForm.on('submit', function (e) {
            e.preventDefault();
            if (e.target.checkValidity()) {
                events.holdInvoice();
            } else {
                $(this).addClass('was-validated');
            }
        });

        releaseHoldBtn.on('click', function () {
            confirmationPrompt(events.releaseHoldInvoice, 'Release Hold',
                'Release this invoice from hold? It will return to the review queue.');
        });

        // Dynamic validation: require adjustment reason when amount differs
        approvedAmountInput.on('input', function () {
            helper.updateAdjustmentReasonRequirement();
        });
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    }
};

const events = {
    submitReview: () => {
        const reviewData = {
            approvedAmount: parseFloat(approvedAmountInput.val()),
            adjustmentReason: adjustmentReasonInput.val().trim()
        };

        disableFormSubmit(true, reviewSubmitBtn);
        disableFormSubmit(true, reviewCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/review',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(reviewData),
            success: function () {
                reviewModal.modal('hide');
                displayToaster('Review Submitted', 'Invoice has been reviewed successfully', 'success');
                reloadPage();
            },
            error: function (xhr) {
                reviewModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to submit review');
                displayToaster('Review Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, reviewSubmitBtn);
                disableFormSubmit(false, reviewCancelBtn);
            }
        });
    },

    approveInvoice: () => {
        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/approve',
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Invoice Approved', 'Invoice has been approved successfully', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to approve invoice');
                displayToaster('Approval Failed', message, 'error');
            }
        });
    },

    rejectInvoice: () => {
        const rejectData = {
            reason: rejectReasonInput.val().trim()
        };

        disableFormSubmit(true, rejectSubmitBtn);
        disableFormSubmit(true, rejectCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/reject',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(rejectData),
            success: function () {
                rejectModal.modal('hide');
                displayToaster('Invoice Rejected', 'Invoice has been rejected', 'success');
                reloadPage();
            },
            error: function (xhr) {
                rejectModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to reject invoice');
                displayToaster('Rejection Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, rejectSubmitBtn);
                disableFormSubmit(false, rejectCancelBtn);
            }
        });
    },

    holdInvoice: () => {
        const holdData = {
            reason: holdReasonInput.val().trim()
        };

        disableFormSubmit(true, holdSubmitBtn);
        disableFormSubmit(true, holdCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/hold',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(holdData),
            success: function () {
                holdModal.modal('hide');
                displayToaster('Invoice On Hold', 'Invoice has been placed on hold', 'success');
                reloadPage();
            },
            error: function (xhr) {
                holdModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to put invoice on hold');
                displayToaster('Hold Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, holdSubmitBtn);
                disableFormSubmit(false, holdCancelBtn);
            }
        });
    },

    releaseHoldInvoice: () => {
        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/release-hold',
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Hold Released', 'Invoice has been released from hold', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to release invoice from hold');
                displayToaster('Release Failed', message, 'error');
            }
        });
    }
};

const helper = {
    validateReviewForm: () => {
        const approvedAmount = parseFloat(approvedAmountInput.val());

        if (isNaN(approvedAmount) || approvedAmount <= 0) {
            displayToaster('Validation Error', 'Approved amount must be greater than zero', 'error');
            return false;
        }

        if (approvedAmount > originalAmount) {
            displayToaster('Validation Error', 'Approved amount cannot exceed the original invoice amount', 'error');
            return false;
        }

        // require adjustment reason when amount differs (use toFixed to avoid float precision issues)
        if (approvedAmount.toFixed(2) !== parseFloat(originalAmount).toFixed(2) && !adjustmentReasonInput.val().trim()) {
            adjustmentReasonInput.addClass('is-invalid');
            displayToaster('Validation Error', 'Please provide a reason for the amount adjustment', 'error');
            return false;
        }

        return true;
    },

    updateAdjustmentReasonRequirement: () => {
        const approvedAmount = parseFloat(approvedAmountInput.val());
        const amountChanged = approvedAmount.toFixed(2) !== parseFloat(originalAmount).toFixed(2);

        if (amountChanged) {
            adjustmentReasonInput.attr('required', 'required');
            adjustmentReasonInput.attr('placeholder', 'Required — explain why the amount was adjusted');
        } else {
            adjustmentReasonInput.removeAttr('required');
            adjustmentReasonInput.removeClass('is-invalid');
            adjustmentReasonInput.attr('placeholder', 'Optional — provide additional notes if needed');
        }
    },

    loadAttachments: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/attachments?ownerType=INVOICE&ownerId=' + invoiceId,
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
        // compact one row per document — file icon, (truncated) name + meta, and small icon-only
        // Preview/Download actions. Stays tidy even with the TT maximum of 10 documents.
        attachments.forEach(function (a, idx) {
            var preview  = '/api/back-office/attachments/' + a.id + '/download?preview=true';
            var download = '/api/back-office/attachments/' + a.id + '/download';
            var icon     = a.contentType === 'application/pdf'
                ? 'bi-file-earmark-pdf-fill text-danger'
                : 'bi-file-earmark-image text-primary';
            var size     = formatBytes(a.sizeBytes);
            var nameSpan = $('<span class="d-block text-dark text-truncate"></span>')
                .text(a.originalFileName).attr('title', a.originalFileName);
            var details  = $('<div class="flex-grow-1 text-truncate mx-2" style="min-width:0;"></div>')
                .append(nameSpan)
                .append($('<small class="text-muted"></small>').text(humaniseContentType(a.contentType) + ' · ' + size));
            var rowClass = 'd-flex align-items-center py-2' + (idx < attachments.length - 1 ? ' border-bottom' : '');
            var row = $('<div class="' + rowClass + '"></div>')
                .append('<i class="' + icon + ' fs-3 flex-shrink-0"></i>')
                .append(details)
                .append('<a class="btn btn-ghost-info btn-icon btn-sm flex-shrink-0 me-1" title="Preview" target="_blank" href="' + preview + '"><i class="bi-eye"></i></a>')
                .append('<a class="btn btn-ghost-success btn-icon btn-sm flex-shrink-0" title="Download" href="' + download + '"><i class="bi-download"></i></a>');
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
    helper.loadAttachments();
});
