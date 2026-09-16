/**
 * Back Office Invoice Details - Review, Approve, Reject Handlers
 */

let reviewForm, reviewModal, reviewSubmitBtn, reviewCancelBtn;
let approvedAmountInput, adjustmentReasonInput;
let approveBtn;
let rejectForm, rejectModal, rejectSubmitBtn, rejectCancelBtn, rejectReasonInput;
let holdForm, holdModal, holdSubmitBtn, holdCancelBtn, holdReasonInput;
let releaseHoldBtn;
let retryForm, retryModal, retrySubmitBtn, retryCancelBtn, retryReasonInput, verifiedAtBankInput;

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
        retryForm = $('#retryForm');
        retryModal = $('#retryModal');
        retrySubmitBtn = $('#retrySubmitBtn');
        retryCancelBtn = $('#retryCancelBtn');
        retryReasonInput = $('#retryReasonInput');
        // present only when the last attempt's outcome was unknown — its absence IS the signal
        // that the failure was definitive and needs no attestation
        verifiedAtBankInput = $('#verifiedAtBankInput');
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
            confirmationPrompt(events.approveInvoice, 'Approve Invoice',
                'This invoice has already been reviewed. Approving it now completes the bank approval'
                + amountSuffix + '.');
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

        $('#resendToDebtorBtn').on('click', function () {
            confirmationPrompt(events.resendToDebtor, 'Resend to Debtor',
                'Queue this invoice for the debtor\'s confirmation again? Their approvers will be notified.');
        });

        retryForm.on('submit', function (e) {
            e.preventDefault();
            if (e.target.checkValidity()) {
                events.retryDisbursement();
            } else {
                $(this).addClass('was-validated');
            }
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

    resendToDebtor: () => {
        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/resend-to-debtor',
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Resent to Debtor',
                    'The invoice is back in the debtor\'s confirmation queue and their approvers have been notified',
                    'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to resend the invoice to the debtor');
                displayToaster('Resend Failed', message, 'error');
            }
        });
    },

    retryDisbursement: () => {
        const retryData = {
            reason: retryReasonInput.val().trim(),
            verifiedAtBank: verifiedAtBankInput.length > 0 && verifiedAtBankInput.is(':checked')
        };

        disableFormSubmit(true, retrySubmitBtn);
        disableFormSubmit(true, retryCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/retry-disbursement',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(retryData),
            success: function () {
                retryModal.modal('hide');
                displayToaster('Retry Queued',
                    'The invoice is back in the disbursement queue and will be re-attempted shortly',
                    'success');
                reloadPage();
            },
            error: function (xhr) {
                retryModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to retry the disbursement');
                displayToaster('Retry Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, retrySubmitBtn);
                disableFormSubmit(false, retryCancelBtn);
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

    loadTimeline: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/review',
            success: function (review) {
                // An invoice raised before the timeline was wired has no review row and the
                // endpoint answers 200 with no body — that is an empty timeline, not a failure.
                helper.renderTimeline(
                    (!isNullOrUndefined(review) && review.reviewEvents) ? review.reviewEvents : []);
            },
            error: function (xhr) {
                displayToaster('Request failed',
                    getSafeErrorMessage(xhr, 'Failed to load the review timeline'), 'error');
            }
        });
    },

    renderTimeline: (timelineEvents) => {
        var list = $('#invoiceTimelineList').empty();
        if (!timelineEvents.length) {
            toggleElementVisibility('invoiceTimelineEmptyDiv', true);
            return;
        }
        toggleElementVisibility('invoiceTimelineEmptyDiv');

        var labels = {
            OPENED: 'Submitted for bank review',
            PROCESSED: 'Reviewed',
            APPROVED: 'Approved',
            REJECTED: 'Rejected',
            HELD: 'Put on hold',
            HOLD_RELEASED: 'Released from hold',
            DISBURSEMENT_FAILED: 'Disbursement failed',
            DISBURSED: 'Disbursed',
            RETRY_REQUESTED: 'Retry requested',
            NOTE: 'Note'
        };
        var icons = {
            OPENED: 'bi-flag text-primary',
            PROCESSED: 'bi-check2-circle text-info',
            APPROVED: 'bi-patch-check-fill text-info',
            REJECTED: 'bi-x-circle-fill text-danger',
            HELD: 'bi-pause-circle text-warning',
            HOLD_RELEASED: 'bi-play-circle text-info',
            DISBURSEMENT_FAILED: 'bi-exclamation-octagon-fill text-danger',
            DISBURSED: 'bi-cash-coin text-success',
            RETRY_REQUESTED: 'bi-arrow-clockwise text-warning',
            NOTE: 'bi-journal-text text-muted'
        };

        // Newest first — the event the officer came for (the latest failure, the retry they just
        // queued) reads at the top; history scrolls below inside the capped card.
        timelineEvents.slice().reverse().forEach(function (e) {
            var row = $('<div class="d-flex align-items-start py-2 border-bottom"/>');
            row.append($('<div class="me-3 pt-1"/>').html(
                '<i class="bi ' + (icons[e.eventType] || 'bi-circle text-muted') + '"></i>'));
            var body = $('<div class="flex-grow-1"/>');
            var header = $('<div/>')
                .append($('<span class="fw-semibold"/>').text(
                    labels[e.eventType] || e.eventType.replaceAll('_', ' ')))
                .append($('<span class="text-muted"/>').text(' — ' + (e.actorName || 'System')));
            body.append(header);
            if (e.message) {
                body.append($('<div class="text-dark"/>').text(e.message));
            }
            if (e.created) {
                body.append($('<small class="text-muted"/>').text(formatDate(e.created)));
            }
            row.append(body);
            list.append(row);
        });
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
    helper.loadTimeline();
});
