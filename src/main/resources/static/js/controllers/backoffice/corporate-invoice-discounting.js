let invoiceDiscountingForm, saveBtn;
let supplierEnabledCheckbox, supplierLimitInput, debtorEnabledCheckbox, debtorLimitInput;

const fieldMap = {
    'invoiceDiscountingSupplierEnabled': 'invoiceDiscountingSupplierEnabled',
    'discountingSupplierLimit': 'discountingSupplierLimit',
    'invoiceDiscountingDebtorEnabled': 'invoiceDiscountingDebtorEnabled',
    'discountingDebtorLimit': 'discountingDebtorLimit'
};

const setup = {
    bindUI: () => {
        invoiceDiscountingForm = $('#invoiceDiscountingForm');
        saveBtn = $('#saveInvoiceDiscountingBtn');
        supplierEnabledCheckbox = $('#invoiceDiscountingSupplierEnabled');
        supplierLimitInput = $('#discountingSupplierLimit');
        debtorEnabledCheckbox = $('#invoiceDiscountingDebtorEnabled');
        debtorLimitInput = $('#discountingDebtorLimit');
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

        const parseOptionalNumber = (raw) => (raw === null || raw === undefined || String(raw).trim() === '')
            ? null : Number(raw);

        const formData = {
            invoiceDiscountingSupplierEnabled: supplierEnabledCheckbox.is(':checked'),
            discountingSupplierLimit: parseOptionalNumber(supplierLimitInput.val()),
            invoiceDiscountingDebtorEnabled: debtorEnabledCheckbox.is(':checked'),
            discountingDebtorLimit: parseOptionalNumber(debtorLimitInput.val())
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
                if (xhr.status === 400 && xhr.responseJSON) {
                    const message = xhr.responseJSON.message || '';
                    if (message.includes('No changes detected')) {
                        displayToaster('No Changes', 'No changes were made', 'warning');
                    } else {
                        displayServerValidationErrors(xhr.responseJSON, fieldMap);
                        displayToaster('Validation Error', 'Please correct the highlighted fields', 'error');
                    }
                } else if (xhr.status === 403) {
                    displayToaster('Error', 'You do not have permission to perform this action', 'error');
                } else {
                    const message = getSafeErrorMessage(xhr, 'Failed to update invoice discounting configuration');
                    displayToaster('Error', message, 'error');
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
