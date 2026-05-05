/**
 * Back Office Invoice Details - Review, Approve, Reject Handlers
 */

let reviewForm, reviewModal, reviewSubmitBtn, reviewCancelBtn;
let approvedAmountInput, adjustmentReasonInput;
let approveModal, approveConfirmBtn, approveCancelBtn;
let rejectForm, rejectModal, rejectSubmitBtn, rejectCancelBtn, rejectReasonInput;
let holdForm, holdModal, holdSubmitBtn, holdCancelBtn, holdReasonInput;
let releaseHoldModal, releaseHoldConfirmBtn, releaseHoldCancelBtn;

const setup = {
    bindUI: () => {
        reviewForm = $('#reviewForm');
        reviewModal = $('#reviewModal');
        reviewSubmitBtn = $('#reviewSubmitBtn');
        reviewCancelBtn = $('#reviewCancelBtn');
        approvedAmountInput = $('#approvedAmountInput');
        adjustmentReasonInput = $('#adjustmentReasonInput');
        approveModal = $('#approveModal');
        approveConfirmBtn = $('#approveConfirmBtn');
        approveCancelBtn = $('#approveCancelBtn');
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
        releaseHoldModal = $('#releaseHoldModal');
        releaseHoldConfirmBtn = $('#releaseHoldConfirmBtn');
        releaseHoldCancelBtn = $('#releaseHoldCancelBtn');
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

        approveConfirmBtn.on('click', function () {
            events.approveInvoice();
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

        releaseHoldConfirmBtn.on('click', function () {
            events.releaseHoldInvoice();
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
        disableFormSubmit(true, approveConfirmBtn);
        disableFormSubmit(true, approveCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/approve',
            contentType: 'application/json; charset=utf-8',
            success: function () {
                approveModal.modal('hide');
                displayToaster('Invoice Approved', 'Invoice has been approved successfully', 'success');
                reloadPage();
            },
            error: function (xhr) {
                approveModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to approve invoice');
                displayToaster('Approval Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, approveConfirmBtn);
                disableFormSubmit(false, approveCancelBtn);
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
        disableFormSubmit(true, releaseHoldConfirmBtn);
        disableFormSubmit(true, releaseHoldCancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/invoice-discounting/' + invoiceId + '/release-hold',
            contentType: 'application/json; charset=utf-8',
            success: function () {
                releaseHoldModal.modal('hide');
                displayToaster('Hold Released', 'Invoice has been released from hold', 'success');
                reloadPage();
            },
            error: function (xhr) {
                releaseHoldModal.modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to release invoice from hold');
                displayToaster('Release Failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, releaseHoldConfirmBtn);
                disableFormSubmit(false, releaseHoldCancelBtn);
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
    }
};

$(document).ready(function () {
    setup.bindUI();
    setup.bindEvents();
    setup.initializeComponents();
    initializeCsrf();
});
