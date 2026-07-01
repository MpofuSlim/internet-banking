let invoiceDiscountingForm, saveBtn;
let supplierEnabledCheckbox, supplierLimitInput, debtorEnabledCheckbox, debtorLimitInput;
let bankClientIdInput, supplierLimitExpiryInput;

const fieldMap = {
    'invoiceDiscountingSupplierEnabled': 'invoiceDiscountingSupplierEnabled',
    'discountingSupplierLimit': 'discountingSupplierLimit',
    'invoiceDiscountingDebtorEnabled': 'invoiceDiscountingDebtorEnabled',
    'discountingDebtorLimit': 'discountingDebtorLimit',
    'bankClientId': 'bankClientId'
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
    },

    attachListeners: () => {
        invoiceDiscountingForm.on('submit', function (e) {
            e.preventDefault();
            events.save();
        });

        supplierEnabledCheckbox.on('change', function () {
            $(this).siblings('.toggle-label').text(this.checked ? 'Enabled' : 'Disabled');
        });

        debtorEnabledCheckbox.on('change', function () {
            $(this).siblings('.toggle-label').text(this.checked ? 'Enabled' : 'Disabled');
        });
    }
};

const events = {
    save: () => {
        clearValidationErrors();

        // a supplier facility must always have an expiry — it cascades to the bank limit
        if (supplierEnabledCheckbox.is(':checked') && !supplierLimitExpiryInput.val()) {
            showFieldError('discountingSupplierLimitExpiry', 'Supplier limit expiry is required when enabled as a supplier');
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
            bankClientId: bankClientIdInput.val().trim() || null
        };

        disableFormSubmit(true, saveBtn);

        $.ajax({
            type: 'PUT',
            url: `/api/back-office/client/${clientId}/invoice-discounting`,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(formData),
            success: function () {
                displayToaster('Success', 'Invoice discounting configuration updated', 'success');
                setTimeout(function () {
                    window.location.reload();
                }, 1000);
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
});
