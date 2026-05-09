/**
 * Corporate Client Details Page - Update Client Details Handler
 * Handles AJAX form submission for updating client information and status changes.
 */

// DOM element references
let clientDetailsForm, saveDetailsBtn;
let clientNameInput, clientEmailInput, authTypeSelect, twoFactorAuthEnabledCheckbox, rtgsStpEnabledCheckbox;
let invoiceDiscountingEnabledCheckbox, discountingFacilityLimitInput;
let activateBtn, deactivateBtn;

// Field mapping: DTO field names to HTML element IDs
const fieldMap = {
    'name': 'clientName',
    'email': 'clientEmail',
    'authType': 'authType',
    'twoFactorAuthEnabled': 'twoFactorAuthEnabled',
    'rtgsStpEnabled': 'rtgsStpEnabled',
    'invoiceDiscountingEnabled': 'invoiceDiscountingEnabled',
    'discountingFacilityLimit': 'discountingFacilityLimit'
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
        invoiceDiscountingEnabledCheckbox = $('#invoiceDiscountingEnabled');
        discountingFacilityLimitInput = $('#discountingFacilityLimit');
        activateBtn = $('#activateBtn');
        deactivateBtn = $('#deactivateBtn');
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

        twoFactorAuthEnabledCheckbox.on('change', function () {
            const label = $(this).siblings('.toggle-label');
            label.text(this.checked ? 'Enabled' : 'Disabled');
        });

        rtgsStpEnabledCheckbox.on('change', function () {
            const label = $(this).siblings('.toggle-label');
            label.text(this.checked ? 'Automatic processing enabled' : 'Manual review required');
        });

        invoiceDiscountingEnabledCheckbox.on('change', function () {
            const label = $(this).siblings('.toggle-label');
            label.text(this.checked ? 'Enabled' : 'Disabled');
        });
    }
};

// Events object - AJAX calls and user interactions
const events = {
    updateClientDetails: () => {
        clearValidationErrors();

        const limitRaw = discountingFacilityLimitInput.val();
        const limitValue = (limitRaw === null || limitRaw === undefined || String(limitRaw).trim() === '')
            ? null : Number(limitRaw);

        const formData = {
            name: clientNameInput.val().trim(),
            email: clientEmailInput.val().trim(),
            authType: authTypeSelect.val(),
            twoFactorAuthEnabled: twoFactorAuthEnabledCheckbox.is(':checked'),
            rtgsStpEnabled: rtgsStpEnabledCheckbox.is(':checked'),
            invoiceDiscountingEnabled: invoiceDiscountingEnabledCheckbox.is(':checked'),
            discountingFacilityLimit: limitValue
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
                displayToaster('Success', 'Client details updated successfully', 'success');
                setTimeout(function () {
                    window.location.reload();
                }, 1000);
            },
            error: function (xhr) {
                if (xhr.status === 400 && xhr.responseJSON) {
                    const message = xhr.responseJSON.message || '';
                    if (message.includes('No changes detected')) {
                        displayToaster('No Changes', 'No changes were made to the client details', 'warning');
                    } else {
                        displayServerValidationErrors(xhr.responseJSON, fieldMap);
                        displayToaster('Validation Error', 'Please correct the highlighted fields', 'error');
                    }
                } else if (xhr.status === 404) {
                    displayToaster('Error', 'Client not found', 'error');
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    const message = xhr.responseJSON?.message || 'Failed to update client details. Please try again.';
                    displayToaster('Error', message, 'error');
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
                displayToaster('Request processed', successNote, 'success');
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
