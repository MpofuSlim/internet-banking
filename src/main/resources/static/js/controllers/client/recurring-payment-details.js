let recurringPaymentId;
let executionsDataTable;

const TX_STATUS_MAP = {
    INITIATED:           {label: 'Initiated',           cssClass: 'bg-soft-primary text-primary'},
    PENDING_VERIFICATION:{label: 'Pending Verification',cssClass: 'bg-soft-info text-info'},
    AUTH_APPROVED:       {label: 'Approved',            cssClass: 'bg-soft-info text-info'},
    BULK_DEBIT_APPROVED: {label: 'Bulk Debit Approved', cssClass: 'bg-soft-info text-info'},
    PARTIALLY_APPROVED:  {label: 'Partially Approved',  cssClass: 'bg-soft-info text-info'},
    COMPLETED:           {label: 'Completed',           cssClass: 'bg-soft-success text-success'},
    REJECTED:            {label: 'Rejected',            cssClass: 'bg-soft-danger text-danger'},
    CANCELLED:           {label: 'Cancelled',           cssClass: 'bg-soft-secondary text-secondary'},
    ERROR:               {label: 'Error',               cssClass: 'bg-soft-danger text-danger'}
};

function getTxStatusBadge(status) {
    var entry = TX_STATUS_MAP[status] || {label: status, cssClass: 'bg-soft-secondary text-secondary'};
    return '<span class="badge ' + entry.cssClass + '">' + entry.label + '</span>';
}

$(document).ready(function () {
    initializeCsrf();
    initializeOtpEvents('#otp-input', '#authCodeInput', 'authInputText');
    initializeExecutionsTable();
    bindEvents();
});

function initializeExecutionsTable() {
    if (!recurringPaymentId) return;
    const columns = [
        {
            data: 'created',
            render: function (data) {
                return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
            }
        },
        {data: 'reference', render: function (data) { return data || '-'; }},
        {
            data: 'amount',
            render: function (data, type, row) {
                if (data == null) return '-';
                return (row.currency ? row.currency + ' ' : '') + Number(data).toFixed(2);
            }
        },
        {
            data: 'status',
            render: function (data) {
                return getTxStatusBadge(data);
            }
        }
    ];

    executionsDataTable = initServerSideDataTable(
        '#executionsDataTable',
        '/api/client/recurring-payment/' + recurringPaymentId + '/executions',
        columns,
        {
            ordering: false,
            pagination: 'executionsPagination',
            entries: 'executionsEntries',
            info: {totalQty: '#executionsTotalQty'}
        }
    );
}

function bindEvents() {
    // Approve flow — opens auth modal, sends 2FA token
    $('#initiateApprovalBtn').on('click', function () {
        $('#authorizationModal').modal('show');
        events.initiateApproval();
    });

    // Reject submit
    $('#rejectScheduleForm').on('submit', function (e) {
        e.preventDefault();
        var form = $(this);
        if (!form[0].checkValidity()) {
            form.addClass('was-validated');
            return;
        }
        events.reject($('#rejectionMessageInput').val());
    });

    // Pause / Resume / Cancel — confirmation flow
    $('#pauseScheduleBtn').on('click', function () {
        confirmationPrompt(events.pause, 'Pause Schedule',
            'Pause this recurring payment? You can resume it later.');
    });

    $('#resumeScheduleBtn').on('click', function () {
        confirmationPrompt(events.resume, 'Resume Schedule',
            'Resume this recurring payment?');
    });

    $('#cancelScheduleBtn').on('click', function () {
        confirmationPrompt(events.cancel, 'Cancel Schedule',
            'Cancel this recurring payment? This cannot be undone.');
    });

    // Auth modal submit
    $('#authForm').on('submit', function (e) {
        e.preventDefault();
        events.submitApproval();
    });

    // Resend token
    $(document).on('click', '.resentTokenBtn', function () {
        events.resendToken(false);
    });
    $(document).on('click', '.resentTokenAlternateChannelBtn', function () {
        events.resendToken(true);
    });

    // Reset auth modal on close
    $('#authorizationModal').on('hidden.bs.modal', function () {
        resetAuthModal();
    });
}

const events = {

    initiateApproval: function () {
        showAuthSpinner('Sending verification code...');

        $.ajax({
            url: '/api/client/recurring-payment/initiate/approval',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: recurringPaymentId}),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    $('#actionIdHiddenInput').val(response.actionId);
                    $('#tokenReferenceHiddenInput').val(response.reference);

                    if (response.twoFactorAuthEnabled) {
                        if (response.deliveryChannel) $('#deliveryChannelSpan').text(response.deliveryChannel);
                        if (response.reference) $('#verificationCodeSpan').text(response.reference);
                        toggleElementVisibility('authReferenceDisplayDiv', true);
                        toggleElementVisibility('authInputDisplayDiv', true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        $('#authHeader').text('2-Step Verification');
                        $('#authorizeBtn').prop('disabled', true);
                        $('#twoStepCodeInput1').focus();
                    } else {
                        toggleElementVisibility('noAuthDisplayDiv', true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        $('#authHeader').text('Authorise Schedule');
                        $('#authorizeBtn').prop('disabled', false);
                    }
                } else {
                    showAuthError(response.responseDescription || 'Could not initiate approval');
                }
            },
            error: function (xhr) {
                showAuthError(getSafeErrorMessage(xhr, 'Could not initiate approval'));
            }
        });
    },

    submitApproval: function () {
        var token = $('#authCodeInput').val();
        var twoFactorVisible = isElementVisible('authReferenceDisplayDiv');
        if (twoFactorVisible && (!token || token.length < 6)) {
            $('#authInputText').text('Enter complete verification code');
            toggleElementVisibility('authInputTextDiv', true);
            return;
        }

        toggleElementVisibility('authInputTextDiv');
        showAuthSpinner('Processing...');
        toggleElementVisibility('authInputDisplayDiv');
        $('#authorizeBtn').prop('disabled', true);

        $.ajax({
            url: '/api/client/recurring-payment/approve',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: $('#actionIdHiddenInput').val(),
                reference: $('#tokenReferenceHiddenInput').val(),
                token: twoFactorVisible ? token : null,
                resourceId: recurringPaymentId,
                status: 'APPROVED'
            }),
            success: function (response) {
                var msg = response.status === 'ACTIVE'
                    ? 'Recurring payment activated.'
                    : (response.responseDescription || 'Approval processed.');
                displayToaster('Request processed', msg, 'success');
                reloadPage(2000);
            },
            error: function (xhr) {
                toggleElementVisibility('authProcessingDisplayDiv');
                if (twoFactorVisible) {
                    toggleElementVisibility('authInputDisplayDiv', true);
                    $('.code-input').val('');
                    $('#authCodeInput').val('');
                } else {
                    toggleElementVisibility('noAuthDisplayDiv', true);
                    $('#authorizeBtn').prop('disabled', false);
                }
                $('#authInputText').text(getSafeErrorMessage(xhr, 'Approval failed'));
                toggleElementVisibility('authInputTextDiv', true);
            }
        });
    },

    reject: function (message) {
        $('#rejectScheduleSubmitBtn').prop('disabled', true);
        $.ajax({
            url: '/api/client/recurring-payment/reject',
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({requestId: recurringPaymentId, message: message}),
            success: function () {
                $('#rejectScheduleModal').modal('hide');
                displayToaster('Request processed', 'Recurring payment rejected.', 'success');
                reloadPage(2000);
            },
            error: function (xhr) {
                $('#rejectScheduleSubmitBtn').prop('disabled', false);
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to reject'), 'error');
            }
        });
    },

    pause: function () {
        showProcessing();
        $.ajax({
            url: '/api/client/recurring-payment/' + recurringPaymentId + '/pause',
            type: 'POST',
            success: function () {
                displayToaster('Request processed', 'Recurring payment paused.', 'success');
                reloadPage(2000);
            },
            error: function (xhr) {
                hideProcessing();
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to pause'), 'error');
            }
        });
    },

    resume: function () {
        showProcessing();
        $.ajax({
            url: '/api/client/recurring-payment/' + recurringPaymentId + '/resume',
            type: 'POST',
            success: function () {
                displayToaster('Request processed', 'Recurring payment resumed.', 'success');
                reloadPage(2000);
            },
            error: function (xhr) {
                hideProcessing();
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to resume'), 'error');
            }
        });
    },

    cancel: function () {
        showProcessing();
        $.ajax({
            url: '/api/client/recurring-payment/' + recurringPaymentId + '/cancel',
            type: 'POST',
            success: function () {
                displayToaster('Request processed', 'Recurring payment cancelled.', 'success');
                reloadPage(2000);
            },
            error: function (xhr) {
                hideProcessing();
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to cancel'), 'error');
            }
        });
    },

    resendToken: function (useAlternateChannel) {
        var url = useAlternateChannel
            ? '/api/client/recurring-payment/resendToken/alternateChannel'
            : '/api/client/recurring-payment/resendToken';

        $('.resentTokenBtn, .resentTokenAlternateChannelBtn').prop('disabled', true);
        $('.code-input').val('');
        $('#authCodeInput').val('');
        toggleElementVisibility('authInputTextDiv');

        $.ajax({
            url: url,
            type: 'POST',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                actionId: $('#actionIdHiddenInput').val(),
                reference: $('#tokenReferenceHiddenInput').val()
            }),
            success: function (response) {
                if (isSuccessfulResponse(response)) {
                    $('#tokenReferenceHiddenInput').val(response.reference);
                    $('#actionIdHiddenInput').val(response.actionId);
                    if (response.reference) $('#verificationCodeSpan').text(response.reference);
                    if (response.deliveryChannel) $('#deliveryChannelSpan').text(response.deliveryChannel);
                    displayToaster('Request processed', response.responseDescription || 'New code sent', 'success');
                } else {
                    displayToaster('Request failed', response.responseDescription || 'Failed to resend', 'error');
                }
            },
            error: function (xhr) {
                displayToaster('Request failed', getSafeErrorMessage(xhr, 'Failed to resend code'), 'error');
            },
            complete: function () {
                $('.resentTokenBtn, .resentTokenAlternateChannelBtn').prop('disabled', false);
                $('#twoStepCodeInput1').focus();
            }
        });
    }
};

function showAuthSpinner(text) {
    toggleElementsVisibility(['authReferenceDisplayDiv', 'noAuthDisplayDiv', 'responseDisplayDiv', 'authInputDisplayDiv']);
    toggleElementVisibility('authProcessingDisplayDiv', true);
    $('#authSpinnerText').text(text || '');
    $('#authHeader').text('Processing Request');
}

function showAuthError(message) {
    toggleElementVisibility('authProcessingDisplayDiv');
    toggleElementVisibility('authInputTextDiv', true);
    $('#authInputText').text(message);
}

function resetAuthModal() {
    $('.code-input').val('');
    $('#authCodeInput').val('');
    $('#authInputText').text('');
    toggleElementsVisibility(['authReferenceDisplayDiv', 'noAuthDisplayDiv', 'authInputDisplayDiv',
        'authInputTextDiv', 'responseDisplayDiv']);
    toggleElementVisibility('authProcessingDisplayDiv', true);
    $('#authorizeBtn').prop('disabled', true);
    $('#authHeader').text('Processing Request');
}

function showProcessing() {
    toggleElementVisibility('requestProcessingDiv', true);
}

function hideProcessing() {
    toggleElementVisibility('requestProcessingDiv');
}
