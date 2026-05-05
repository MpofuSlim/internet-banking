/**
 * Debtor Details Page - Update Debtor Details and Status Handler
 */

let debtorDetailsForm, saveDetailsBtn;
let debtorNotesInput;
let activateBtn, deactivateBtn;

const setup = {
    bindUI: () => {
        debtorDetailsForm = $('#debtorDetailsForm');
        saveDetailsBtn = $('#saveDetailsBtn');
        debtorNotesInput = $('#debtorNotes');
        activateBtn = $('#activateBtn');
        deactivateBtn = $('#deactivateBtn');
    },

    attachListeners: () => {
        debtorDetailsForm.on('submit', function (e) {
            e.preventDefault();
            events.updateDebtorDetails();
        });

        if (activateBtn.length) {
            activateBtn.on('click', function () {
                events.updateDebtorStatus('activate');
            });
        }

        if (deactivateBtn.length) {
            deactivateBtn.on('click', function () {
                events.updateDebtorStatus('deactivate');
            });
        }
    }
};

const events = {
    updateDebtorDetails: () => {
        const formData = {
            notes: debtorNotesInput.val().trim()
        };

        disableFormSubmit(true, saveDetailsBtn);

        $.ajax({
            type: 'PUT',
            url: '/api/back-office/debtors/' + debtorId,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function () {
                displayToaster('Success', 'Debtor details updated successfully', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update debtor details');
                displayToaster('Error', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, saveDetailsBtn);
            }
        });
    },

    updateDebtorStatus: (action) => {
        const successNote = action === 'activate'
            ? 'Debtor has been successfully activated'
            : 'Debtor has been successfully deactivated';

        $.ajax({
            type: 'POST',
            url: '/api/back-office/debtors/' + debtorId + '/' + action,
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Request processed', successNote, 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update debtor status');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.attachListeners();
});
