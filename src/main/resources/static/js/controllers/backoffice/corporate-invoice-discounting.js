let invoiceDiscountingForm, saveBtn;
let supplierEnabledCheckbox, supplierLimitInput, debtorEnabledCheckbox, debtorLimitInput;
let bankClientIdInput, bankFacilityAccountInput, supplierLimitExpiryInput;
let discountRateInput, feeRateInput;

const fieldMap = {
    'invoiceDiscountingSupplierEnabled': 'invoiceDiscountingSupplierEnabled',
    'discountingSupplierLimit': 'discountingSupplierLimit',
    'invoiceDiscountingDebtorEnabled': 'invoiceDiscountingDebtorEnabled',
    'discountingDebtorLimit': 'discountingDebtorLimit',
    'bankClientId': 'bankClientId',
    'bankFacilityAccount': 'bankFacilityAccount',
    'discountingDiscountRate': 'discountingDiscountRate',
    'discountingFeeRate': 'discountingFeeRate'
};

const helpers = {
    // The marker div is rendered only for holders of INVOICE_DISCOUNTING_LIMITS_MANAGE, so its presence IS
    // the authority check — same idiom as canManageRtgsHolidays on the RTGS holiday calendar.
    canManageLimits: () => document.getElementById('canManageInvoiceDiscountingLimits') !== null
};

const setup = {
    bindUI: () => {
        invoiceDiscountingForm = $('#invoiceDiscountingForm');
        saveBtn = $('#saveInvoiceDiscountingBtn');
        supplierEnabledCheckbox = $('#invoiceDiscountingSupplierEnabled');
        supplierLimitInput = $('#discountingSupplierLimit');
        supplierLimitExpiryInput = $('#discountingSupplierLimitExpiry');
        debtorEnabledCheckbox = $('#invoiceDiscountingDebtorEnabled');
        debtorLimitInput = $('#discountingDebtorLimit');
        bankClientIdInput = $('#bankClientId');
        bankFacilityAccountInput = $('#bankFacilityAccount');
        // core-banking identifiers are digits: drop anything else as it is typed or pasted, so the
        // "digits only" validation below is a backstop rather than the first thing the user hears
        bankClientIdInput.add(bankFacilityAccountInput).on('input', function () {
            const digits = this.value.replace(/\D/g, '');
            if (digits !== this.value) {
                this.value = digits;
            }
        });
        discountRateInput = $('#discountingDiscountRate');
        feeRateInput = $('#discountingFeeRate');
    },

    applyReadOnlyState: () => {
        if (helpers.canManageLimits()) {
            return;
        }

        // Save is already absent server-side; disabling the fields stops the screen inviting an edit
        // the PUT would refuse anyway.
        invoiceDiscountingForm.find('input, select, textarea').prop('disabled', true);
        toggleElementVisibility('invoiceDiscountingReadOnlyNote', true);
    },

    attachListeners: () => {
        invoiceDiscountingForm.on('submit', function (e) {
            e.preventDefault();
            events.save();
        });

        supplierEnabledCheckbox.on('change', function () {
            $(this).siblings('.toggle-label').text(this.checked ? 'Enabled' : 'Disabled');
            // the supplier's settings only mean something once it is one
            toggleElementVisibility('supplierFields', this.checked);
        });

        debtorEnabledCheckbox.on('change', function () {
            $(this).siblings('.toggle-label').text(this.checked ? 'Enabled' : 'Disabled');
            toggleElementVisibility('debtorFields', this.checked);
        });
    }
};

const events = {
    save: () => {
        // Enter inside a field still submits a form whose Save button was never rendered.
        if (!helpers.canManageLimits()) {
            return;
        }

        clearValidationErrors();

        // a supplier facility must always have an expiry — it cascades to the bank limit
        if (supplierEnabledCheckbox.is(':checked') && !supplierLimitExpiryInput.val()) {
            showFieldError('discountingSupplierLimitExpiry', 'Supplier limit expiry is required when enabled as a supplier');
            return;
        }

        // ...and pricing: there is no global rate fallback, so a supplier without rates is a supplier
        // whose invoices cannot be quoted. Mirrors the server guard, which is the one that counts.
        if (supplierEnabledCheckbox.is(':checked') && !discountRateInput.val()) {
            showFieldError('discountingDiscountRate', 'Discount rate is required when enabled as a supplier');
            return;
        }

        if (supplierEnabledCheckbox.is(':checked') && !feeRateInput.val()) {
            showFieldError('discountingFeeRate', 'Fee rate is required when enabled as a supplier');
            return;
        }

        // ...and the account the payouts come out of. Mirrors the server guard, which is the one that counts.
        if (supplierEnabledCheckbox.is(':checked') && !bankFacilityAccountInput.val().trim()) {
            showFieldError('bankFacilityAccount', 'Facility account is required when enabled as a supplier');
            return;
        }
        if (bankFacilityAccountInput.val().trim() && !/^\d+$/.test(bankFacilityAccountInput.val().trim())) {
            showFieldError('bankFacilityAccount', 'Facility account must be digits only');
            return;
        }

        const parseOptionalNumber = (raw) => (raw === null || raw === undefined || String(raw).trim() === '')
            ? null : Number(raw);

        const formData = {
            invoiceDiscountingSupplierEnabled: supplierEnabledCheckbox.is(':checked'),
            discountingSupplierLimit: parseOptionalNumber(supplierLimitInput.val()),
            discountingSupplierLimitExpiry: supplierLimitExpiryInput.val() || null,
            invoiceDiscountingDebtorEnabled: debtorEnabledCheckbox.is(':checked'),
            discountingDebtorLimit: parseOptionalNumber(debtorLimitInput.val()),
            bankClientId: bankClientIdInput.val().trim() || null,
            bankFacilityAccount: bankFacilityAccountInput.val().trim() || null,
            discountingDiscountRate: parseOptionalNumber(discountRateInput.val()),
            discountingFeeRate: parseOptionalNumber(feeRateInput.val())
        };

        disableFormSubmit(true, saveBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/${clientId}/invoice-discounting`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function () {
                displayToaster('Success', 'Invoice discounting configuration updated', 'success');
                reloadPage(1000);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to update invoice discounting configuration');
                if (message.toLowerCase().includes('no changes')) {
                    displayToaster('No Changes', 'No changes were made', 'warning');
                } else {
                    displayToaster('Request failed', message, 'error');
                }
            },
            complete: function () {
                disableFormSubmit(false, saveBtn);
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.attachListeners();
    setup.applyReadOnlyState();
});
