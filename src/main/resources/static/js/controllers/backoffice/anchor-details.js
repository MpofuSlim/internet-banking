/**
 * Anchor Details Page - Update Anchor Details and Status Handler
 */

let anchorDetailsForm, saveDetailsBtn;
let contactEmailInput, contactPhoneInput, anchorAddressInput, anchorNotesInput;
let activateBtn, deactivateBtn;

const setup = {
    bindUI: () => {
        anchorDetailsForm = $('#anchorDetailsForm');
        saveDetailsBtn = $('#saveDetailsBtn');
        contactEmailInput = $('#contactEmail');
        contactPhoneInput = $('#contactPhone');
        anchorAddressInput = $('#anchorAddress');
        anchorNotesInput = $('#anchorNotes');
        activateBtn = $('#activateBtn');
        deactivateBtn = $('#deactivateBtn');
    },

    attachListeners: () => {
        anchorDetailsForm.on('submit', function (e) {
            e.preventDefault();
            events.updateAnchorDetails();
        });

        if (activateBtn.length) {
            activateBtn.on('click', function () {
                events.updateAnchorStatus('activate');
            });
        }

        if (deactivateBtn.length) {
            deactivateBtn.on('click', function () {
                events.updateAnchorStatus('deactivate');
            });
        }
    }
};

const events = {
    updateAnchorDetails: () => {
        const formData = {
            contactEmail: contactEmailInput.val().trim(),
            contactPhone: contactPhoneInput.val().trim(),
            address: anchorAddressInput.val().trim(),
            notes: anchorNotesInput.val().trim()
        };

        disableFormSubmit(true, saveDetailsBtn);

        $.ajax({
            type: 'PUT',
            url: '/api/back-office/anchors/' + anchorId,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function () {
                displayToaster('Success', 'Anchor details updated successfully', 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update anchor details');
                displayToaster('Error', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, saveDetailsBtn);
            }
        });
    },

    updateAnchorStatus: (action) => {
        const successNote = action === 'activate'
            ? 'Anchor has been successfully activated'
            : 'Anchor has been successfully deactivated';

        $.ajax({
            type: 'POST',
            url: '/api/back-office/anchors/' + anchorId + '/' + action,
            contentType: 'application/json; charset=utf-8',
            success: function () {
                displayToaster('Request processed', successNote, 'success');
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update anchor status');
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
