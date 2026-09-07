/**
 * Corporate Client Details Page - Update Client Details Handler
 * Handles AJAX form submission for updating client information and status changes.
 */

// DOM element references
let clientDetailsForm, saveDetailsBtn;
let clientNameInput, clientEmailInput, authTypeSelect, twoFactorAuthEnabledCheckbox, rtgsStpEnabledCheckbox;
let activateBtn, deactivateBtn, convertToIndividualBtn;

// Field mapping: DTO field names to HTML element IDs
const fieldMap = {
    'name': 'clientName',
    'email': 'clientEmail',
    'authType': 'authType',
    'twoFactorAuthEnabled': 'twoFactorAuthEnabled',
    'rtgsStpEnabled': 'rtgsStpEnabled'
};

// Setup object - initialization
const setup = {
    bindUI: () => {
        clientDetailsForm = $('#clientDetailsForm');
        saveDetailsBtn = $('#saveDetailsBtn');
        clientNameInput = $('#clientName');
        clientEmailInput = $('#clientEmail');
        authTypeSelect = $('#authType');
        twoFactorAuthEnabledCheckbox = $('#twoFactorAuthEnabled');
        rtgsStpEnabledCheckbox = $('#rtgsStpEnabled');
        activateBtn = $('#activateBtn');
        deactivateBtn = $('#deactivateBtn');
        convertToIndividualBtn = $('#convertToIndividualBtn');
    },

    attachListeners: () => {
        clientDetailsForm.on('submit', function (e) {
            e.preventDefault();
            events.updateClientDetails();
        });

        if (activateBtn.length) {
            activateBtn.on('click', function () {
                events.updateClientStatus('ACTIVE');
            });
        }

        if (deactivateBtn.length) {
            deactivateBtn.on('click', function () {
                events.updateClientStatus('INACTIVE');
            });
        }

        if (convertToIndividualBtn.length) {
            convertToIndividualBtn.on('click', function () {
                confirmationPrompt(
                    () => events.convertToIndividual(),
                    'Convert to individual?',
                    'This turns the company profile into a personal one. It will approve its own payments '
                    + 'with no second approver, and this cannot be undone. Continue?');
            });
        }

        twoFactorAuthEnabledCheckbox.on('change', function () {
            const label = $(this).siblings('.toggle-label');
            label.text(this.checked ? 'Enabled' : 'Disabled');
        });

        rtgsStpEnabledCheckbox.on('change', function () {
            const label = $(this).siblings('.toggle-label');
            label.text(this.checked ? 'Automatic processing enabled' : 'Manual review required');
        });
    }
};

// Events object - AJAX calls and user interactions
const events = {
    updateClientDetails: () => {
        clearValidationErrors();

        const formData = {
            name: clientNameInput.val().trim(),
            email: clientEmailInput.val().trim(),
            authType: authTypeSelect.val(),
            twoFactorAuthEnabled: twoFactorAuthEnabledCheckbox.is(':checked'),
            rtgsStpEnabled: rtgsStpEnabledCheckbox.is(':checked')
        };

        if (!helpers.validateForm(formData)) {
            return;
        }

        disableFormSubmit(true, saveDetailsBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/${clientId}/details`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function (response) {
                displayChangeOutcome(response, 'Client details updated successfully');
                setTimeout(function () {
                    window.location.reload();
                }, 1000);
            },
            error: function (xhr) {
                if (xhr.status === 400 && xhr.responseJSON) {
                    const message = xhr.responseJSON.message || '';
                    const hasFieldErrors = Array.isArray(xhr.responseJSON.errors)
                            && xhr.responseJSON.errors.length > 0;
                    if (message.includes('No changes detected')) {
                        displayToaster('No Changes', 'No changes were made to the client details', 'warning');
                    } else if (hasFieldErrors) {
                        displayServerValidationErrors(xhr.responseJSON, fieldMap);
                        displayToaster('Validation Error', 'Please correct the highlighted fields', 'error');
                    } else {
                        // A 400 with a message and no field errors is the server REFUSING the change,
                        // not a typo — dual control's "a change to this record is already waiting for
                        // approval" arrives this way. Telling that operator to correct highlighted
                        // fields (there are none) or to try again (it will fail identically every
                        // time) hides the one sentence that explains what to do.
                        displayToaster('Request failed', getSafeErrorMessage(xhr,
                                'Failed to update client details. Please try again.'), 'error');
                    }
                } else if (xhr.status === 404) {
                    displayToaster('Error', 'Client not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    // Plain-text 400s (the server refusing the change, dual control's "already awaiting
                    // approval" among them) carry no responseJSON, so they land here: read the body.
                    displayToaster('Error', getSafeErrorMessage(xhr,
                            'Failed to update client details. Please try again.'), 'error');
                }
            },
            complete: function () {
                disableFormSubmit(false, saveDetailsBtn);
            }
        });
    },

    updateClientStatus: (status) => {
        const successNote = status === 'ACTIVE' ? 'Client has been successfully activated'
            : 'Client has been successfully deactivated';

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/status`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({ id: clientId, status: status }),
            success: function (response) {
                displayChangeOutcome(response, successNote);
                setTimeout(function () {
                    window.location.reload();
                }, 1000);
            },
            error: function (xhr) {
                if (xhr.status === 404) {
                    displayToaster('Error', 'Client not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    displayToaster('Request failed', 'Failed to update client status', 'error');
                }
            }
        });
    },

    convertToIndividual: () => {
        disableFormSubmit(true, convertToIndividualBtn);

        $.ajax({
            type: 'POST',
            url: `/api/back-office/client/${clientId}/convert-to-individual`,
            contentType: 'application/json; charset=utf-8',
            success: function (response) {
                // Only follow the client to its new home once it actually HAS one. While the
                // conversion waits for a second officer the client is still a corporate, and the
                // individual profile page would load with every panel erroring — which reads as the
                // conversion having broken something, rather than as it simply not having happened.
                if (displayChangeOutcome(response, 'Profile converted to an individual')) {
                    setTimeout(function () {
                        window.location.href = `/back-office/clients/individuals/${clientId}`;
                    }, 1500);
                    return;
                }
                reloadPage();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to convert this profile. Please try again.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, convertToIndividualBtn);
            }
        });
    }
};

// Helpers object - page-specific utility functions
const helpers = {
    validateForm: (formData) => {
        let isValid = true;

        if (!formData.name) {
            showFieldError('clientName', 'Name is required');
            isValid = false;
        }

        if (!formData.email) {
            showFieldError('clientEmail', 'Email is required');
            isValid = false;
        } else if (!isValidEmail(formData.email)) {
            showFieldError('clientEmail', 'Please enter a valid email address');
            isValid = false;
        }

        return isValid;
    }
};

// Initialization
$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.attachListeners();
});
