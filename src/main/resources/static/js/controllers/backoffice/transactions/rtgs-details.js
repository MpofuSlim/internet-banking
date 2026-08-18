const setup = {
    loadData: () => {
        events.initializeComponents();
        events.bindEvents();
        events.initStickyBlock();
    }
}

const events = {
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
    },

    initStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        });
    },

    bindEvents: () => {
        $('#approveStpBtn').on('click', function() {
            confirmationPrompt(events.approveTransaction, 'Approve RTGS Transaction',
                'Approve and send this RTGS transaction for submission?');
        });

        $('#rejectModal').on('show.bs.modal', function() {
            $('#rejectReason').val('');
            $('#rejectForm').removeClass('was-validated');
        });

        $('#rejectForm').on('submit', function(e) {
            e.preventDefault();

            if (e.target.checkValidity()) {
                const reason = $('#rejectReason').val().trim();
                events.rejectTransaction(reason);
            } else {
                $(this).addClass('was-validated');
            }
        });

        $(document).on('click', '.downloadTranConfirmationBtn', function () {
            events.downloadTranConfirmation();
        });
    },

    downloadTranConfirmation: () => {
        let url = `/api/back-office/transactions/rtgs/${transactionId}/report`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            displayToaster('Download blocked', 'Please allow pop-ups to download the confirmation', 'warning');
        }
    },

    approveTransaction: () => {
        $('#approveStpBtn').prop('disabled', true).html('<span class="spinner-border spinner-border-sm me-1"></span> Processing...');

        $.ajax({
            type: "POST",
            url: `/api/back-office/transactions/rtgs/${transactionId}/approve`,
            contentType: "application/json",
            success: function(response) {
                if (response.responseCode === '00') {
                    displayToaster('Success', 'Transaction approved for submission', 'success');
                    setTimeout(function() {
                        window.location.reload();
                    }, 1500);
                } else {
                    displayToaster('Error', response.responseDescription || 'Failed to approve transaction', 'error');
                    $('#approveStpBtn').prop('disabled', false).html('<i class="bi-check-circle me-1"></i> Approve for Submission');
                }
            },
            error: function(xhr) {
                displayToaster('Error', getSafeErrorMessage(xhr, 'An error occurred while approving the transaction'), 'error');
                $('#approveStpBtn').prop('disabled', false).html('<i class="bi-check-circle me-1"></i> Approve for Submission');
            }
        });
    },

    rejectTransaction: (reason) => {
        $('#confirmRejectBtn').prop('disabled', true).html('<span class="spinner-border spinner-border-sm me-1"></span> Processing...');

        $.ajax({
            type: "POST",
            url: `/api/back-office/transactions/rtgs/${transactionId}/reject`,
            contentType: "application/json",
            data: JSON.stringify({ reason: reason }),
            success: function(response) {
                if (response.responseCode === '00') {
                    displayToaster('Success', 'STP submission rejected', 'success');
                    $('#rejectModal').modal('hide');
                    setTimeout(function() {
                        window.location.reload();
                    }, 1500);
                } else {
                    displayToaster('Error', response.responseDescription || 'Failed to reject transaction', 'error');
                    $('#confirmRejectBtn').prop('disabled', false).html('Reject');
                }
            },
            error: function(xhr) {
                displayToaster('Error', getSafeErrorMessage(xhr, 'An error occurred while rejecting the transaction'), 'error');
                $('#confirmRejectBtn').prop('disabled', false).html('Reject');
            }
        });
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.loadData();
});
