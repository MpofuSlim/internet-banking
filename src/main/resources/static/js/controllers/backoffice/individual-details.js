let detailsForm, detailsSaveBtn, detailsResetBtn;
let clientNameInput, clientEmailInput, clientTwoFactorToggle, clientRtgsStpToggle;
let resetPasswordBtn, activateUserBtn, deactivateUserBtn, blockClientBtn, unblockClientBtn, deleteProfileBtn;

const setup = {
    bindUI: () => {
        detailsForm = $('#individualDetailsForm');
        detailsSaveBtn = $('#detailsSaveBtn');
        detailsResetBtn = $('#detailsResetBtn');
        clientNameInput = $('#clientName');
        clientEmailInput = $('#clientEmail');
        clientTwoFactorToggle = $('#clientTwoFactor');
        clientRtgsStpToggle = $('#clientRtgsStp');
        resetPasswordBtn = $('#resetPasswordBtn');
        activateUserBtn = $('#activateUserBtn');
        deactivateUserBtn = $('#deactivateUserBtn');
        blockClientBtn = $('#blockClientBtn');
        unblockClientBtn = $('#unblockClientBtn');
        deleteProfileBtn = $('#deleteProfileBtn');
    },

    onClickEvents: () => {
        detailsResetBtn.on('click', function () {
            window.location.reload();
        });

        resetPasswordBtn.on('click', function () {
            confirmationPrompt(() => events.initiatePasswordReset($(this).data('user-id')),
                'Send password reset link',
                'Email this client a link to set a new password? Their current password keeps working until they complete the reset.');
        });

        activateUserBtn.on('click', function () {
            confirmationPrompt(() => events.updateUserStatus($(this).data('user-id'), 'ACTIVE'),
                'Activate user', 'They will be able to sign in again. Continue?');
        });

        deactivateUserBtn.on('click', function () {
            confirmationPrompt(() => events.updateUserStatus($(this).data('user-id'), 'INACTIVE'),
                'Deactivate user',
                'They will be signed out and blocked from signing in until you reactivate them. Continue?');
        });

        blockClientBtn.on('click', function () {
            confirmationPrompt(() => events.updateClientStatus('INACTIVE'),
                'Deactivate Client',
                'The profile will be marked inactive. Their accounts and history are kept, and you can activate it again. Continue?');
        });

        unblockClientBtn.on('click', function () {
            // Mirrors the honest wording on the Options card: Participant.active is not read on login,
            // on session revalidation or on the money path, so activating the CLIENT does not by itself
            // restore a sign-in — the login user does. Do not promise what the flag does not do.
            confirmationPrompt(() => events.updateClientStatus('ACTIVE'),
                'Activate Client',
                'The profile will be marked active again. If their login user is deactivated, activate it above to let them sign in. Continue?');
        });

        // Keep the switch labels reading the CURRENT state, as on the corporate detail page — the
        // explanation lives in the form-text beneath and does not change.
        clientTwoFactorToggle.on('change', function () {
            $(this).siblings('.toggle-label').text(this.checked ? 'Enabled' : 'Disabled');
        });

        clientRtgsStpToggle.on('change', function () {
            $(this).siblings('.toggle-label')
                .text(this.checked ? 'Automatic processing enabled' : 'Manual review required');
        });

        deleteProfileBtn.on('click', function () {
            confirmationPrompt(() => events.deleteProfile(),
                'Permanently delete profile',
                'This removes the profile and its login for good, and cannot be undone. It is refused if the '
                + 'profile still has linked accounts or payments in progress. Continue?');
        });
    },

    onFormSubmit: () => {
        detailsForm.on('submit', function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.updateDetails();
            } else {
                $(this).addClass('was-validated');
            }
        });
    }
}

const events = {
    updateDetails: () => {
        $.ajax({
            type: 'PUT',
            url: `/api/back-office/individual/${clientId}/details`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                name: clientNameInput.val(),
                email: clientEmailInput.val(),
                // Locked server-side too — an individual is their own approver, so no other type is valid.
                authType: 'SIMPLE',
                twoFactorAuthEnabled: clientTwoFactorToggle.is(':checked'),
                rtgsStpEnabled: clientRtgsStpToggle.is(':checked')
            }),
            beforeSend: function () {
                disableFormSubmit(true, detailsSaveBtn, detailsResetBtn);
            },
            success: function () {
                displayToaster('Request processed', 'Profile updated', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update the profile.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, detailsSaveBtn, detailsResetBtn);
            }
        });
    },

    updateClientStatus: (status) => {
        $.ajax({
            type: 'PUT',
            url: `/api/back-office/individual/${clientId}/status`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ id: clientId, status: status }),
            success: function () {
                displayToaster('Request processed',
                    status === 'ACTIVE' ? 'Profile unblocked' : 'Profile blocked', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update the profile status.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    updateUserStatus: (userId, status) => {
        $.ajax({
            type: 'PUT',
            url: `/api/back-office/individual/${clientId}/user/status`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ id: userId, status: status }),
            success: function () {
                displayToaster('Request processed',
                    status === 'ACTIVE' ? 'User activated' : 'User deactivated', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update the user.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    deleteProfile: () => {
        $.ajax({
            type: 'DELETE',
            url: `/api/back-office/individual/${clientId}`,
            success: function () {
                displayToaster('Request processed', 'Profile permanently deleted', 'success');
                // The profile is gone — send the operator back to the Individuals list.
                setTimeout(function () {
                    window.location.href = '/back-office/clients/individuals';
                }, 1500);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to delete the profile.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    initiatePasswordReset: (userId) => {
        $.ajax({
            type: 'POST',
            url: `/api/back-office/individual/${clientId}/user/${userId}/initiatePasswordReset`,
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Request processed', 'Password reset link sent', 'success');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to send the password reset link.');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.onClickEvents();
    setup.onFormSubmit();
    initializeCsrf();
});
