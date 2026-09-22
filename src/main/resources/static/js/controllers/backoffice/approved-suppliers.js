/*
 * Approved Suppliers — an anchor's (debtor's) list of the suppliers it will accept invoices from.
 *
 * Mounted on the corporate invoice-discounting tab, beneath the configuration form, and only when the
 * corporate is enabled as a debtor (the template renders neither the card nor the modal otherwise).
 * No-ops when the card is absent, so it is safe to load unconditionally.
 *
 * Requires the page global `clientId` (the debtor). Modelled on profile-access.js: a type-to-search
 * picker of candidates loaded per open, rows re-rendered after every change.
 */
let approvedSuppliersSection, approvedSuppliersTableBody;
let addSupplierModal, addSupplierForm, supplierSelect, suggestedDiscountRateInput, suggestedFeeRateInput;
let addSupplierSubmitBtn, addSupplierCancelBtn;

const approvedSuppliersHelpers = {
    // Same marker idiom as the configuration form above: the Add button is rendered only for holders
    // of INVOICE_DISCOUNTING_LIMITS_MANAGE, and the Remove buttons follow it.
    canManage: () => document.getElementById('addSupplierBtn') !== null,

    supplierSelectInstance: () => supplierSelect.length ? supplierSelect[0].tomselect : null,

    // Invalid styling must land on the Tom Select wrapper (it inherits form-select) to be visible.
    markSupplierSelectInvalid: (invalid) => {
        const ts = approvedSuppliersHelpers.supplierSelectInstance();
        const target = ts ? $(ts.wrapper) : supplierSelect;
        target.toggleClass('is-invalid', invalid);
    },

    resetAddSupplierModal: () => {
        const ts = approvedSuppliersHelpers.supplierSelectInstance();
        if (ts) {
            ts.clear(true);
        }
        approvedSuppliersHelpers.markSupplierSelectInvalid(false);
        suggestedDiscountRateInput.val('');
        suggestedFeeRateInput.val('');
        clearValidationErrors();
    },

    populateSupplierSelect: (candidates) => {
        const ts = approvedSuppliersHelpers.supplierSelectInstance();
        if (!ts) {
            return;
        }

        // Rebuild the option set from scratch each open — a stale roster could offer a corporate that
        // was listed since. Clear silently so no change event fires mid-rebuild.
        ts.clear(true);
        ts.clearOptions();
        candidates.forEach(function (candidate) {
            ts.addOption({value: candidate.id, text: candidate.name});
        });
        ts.refreshOptions(false);
    },

    formatRate: (rate, suffix) => (isNullOrUndefined(rate) ? null : Number(rate).toFixed(2) + suffix),

    renderMessage: (message) => {
        approvedSuppliersTableBody.empty()
            .append($('<tr>').append(
                $('<td>').attr('colspan', 4).addClass('text-center text-muted py-4').text(message)));
    },

    renderRows: (entries) => {
        if (entries.length === 0) {
            approvedSuppliersHelpers.renderMessage(
                'No approved suppliers yet. Add the suppliers this debtor has agreed to have invoices discounted from.');
            return;
        }

        approvedSuppliersTableBody.empty();
        entries.forEach(function (entry) {
            approvedSuppliersTableBody.append(approvedSuppliersHelpers.buildRow(entry));
        });

        // Stamp column headers onto the cells so the table reflows into cards on phones
        applyMobileCardLabels('#approvedSuppliersTable');
    },

    buildRow: (entry) => {
        const row = $('<tr>');

        // ONE child per cell — the shared mobile card layer turns each td into a nowrap flex row, so
        // several children would scroll the card sideways at 375px. .text() throughout: names are
        // client-entered and must never be parsed as HTML.
        //
        // Supplier — the name (a link to its own setup tab), with whether it is set up yet beneath.
        // Setup state is an attribute OF the supplier, not a fact of its own, so it shares the cell
        // rather than owning a column: five columns overflowed the col-lg-8 card into a sideways
        // scroll on an ordinary desktop. A listed-but-not-set-up supplier is the normal state right
        // after capture; naming it stops "why can't they submit?" landing on this page.
        const supplier = $('<div>');
        supplier.append($('<a>').addClass('d-block')
            .attr('href', `/back-office/clients/corporates/${entry.supplierParticipantId}/invoice-discounting`)
            .text(entry.supplierName));
        supplier.append(entry.supplierEnabled
            ? $('<span>').addClass('badge bg-soft-success text-success').text('SET UP')
            : $('<span>').addClass('badge bg-soft-warning text-warning').text('NOT SET UP'));
        row.append($('<td>').append(supplier));

        // Two unbreakable lines, like the Added column: on a 375px card the label keeps its full
        // width and a one-line "12.00% p.a. · 2.50% fee" was breaking mid-token in what was left.
        const discount = approvedSuppliersHelpers.formatRate(entry.suggestedDiscountRate, '% p.a.');
        const fee = approvedSuppliersHelpers.formatRate(entry.suggestedFeeRate, '% fee');
        const rates = $('<td>');
        if (discount === null && fee === null) {
            rates.append($('<span>').addClass('text-muted').text('None suggested'));
        } else {
            rates.append($('<div>')
                .append($('<span>').addClass('d-block text-nowrap')
                    .text(discount === null ? 'No discount rate' : discount))
                .append($('<span>').addClass('d-block text-nowrap')
                    .text(fee === null ? 'No fee rate' : fee)));
        }
        row.append(rates);

        const added = $('<div>');
        if (entry.created) {
            added.append($('<span>').addClass('d-block text-nowrap')
                .text(moment(entry.created).format('DD MMM YYYY HH:mm')));
        }
        if (entry.capturedByName) {
            added.append($('<small>').addClass('d-block text-muted').text('by ' + entry.capturedByName));
        }
        row.append($('<td>').append(added));

        const actions = $('<td>');
        if (approvedSuppliersHelpers.canManage()) {
            actions.append($('<button>').attr('type', 'button')
                .addClass('btn btn-sm btn-soft-danger js-remove-supplier')
                .attr('data-entry-id', entry.id)
                .attr('data-supplier-name', entry.supplierName)
                .html('<i class="bi-trash me-1"></i>Remove'));
        } else {
            actions.append($('<span>').addClass('fs-6 text-muted').text('View only'));
        }
        row.append(actions);

        return row;
    }
};

const approvedSuppliersApi = {
    baseUrl: () => `/api/back-office/client/${clientId}/invoice-discounting/suppliers`,

    load: () => {
        $.ajax({
            type: 'GET',
            url: approvedSuppliersApi.baseUrl(),
            success: function (response) {
                approvedSuppliersHelpers.renderRows(isNullOrUndefined(response) ? [] : response);
            },
            error: function (xhr) {
                approvedSuppliersHelpers.renderMessage('Could not load approved suppliers. Refresh the page to try again.');
                const message = getSafeErrorMessage(xhr, 'Failed to load approved suppliers. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    loadCandidates: () => {
        $.ajax({
            type: 'GET',
            url: `${approvedSuppliersApi.baseUrl()}/candidates`,
            success: function (response) {
                approvedSuppliersHelpers.populateSupplierSelect(isNullOrUndefined(response) ? [] : response);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to load corporates. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    add: () => {
        const ts = approvedSuppliersHelpers.supplierSelectInstance();
        const supplierParticipantId = ts ? ts.getValue() : supplierSelect.val();

        clearValidationErrors();

        if (!supplierParticipantId) {
            // At the field, not only in a toast: the message must sit beside the control it is about.
            // Written here rather than in the template because clearValidationErrors() blanks every
            // .invalid-feedback on the page, so static text would be wiped before it was ever seen.
            approvedSuppliersHelpers.markSupplierSelectInvalid(true);
            $('#supplierSelectError').text('Please choose a supplier');
            displayToaster('Validation error', 'Please choose a supplier', 'error');
            return;
        }
        approvedSuppliersHelpers.markSupplierSelectInvalid(false);

        const parseOptionalNumber = (raw) => (raw === null || raw === undefined || String(raw).trim() === '')
            ? null : Number(raw);
        const suggestedDiscountRate = parseOptionalNumber(suggestedDiscountRateInput.val());
        const suggestedFeeRate = parseOptionalNumber(suggestedFeeRateInput.val());

        if (suggestedDiscountRate !== null && suggestedDiscountRate < 0) {
            showFieldError('suggestedDiscountRate', 'Suggested discount rate cannot be negative');
            return;
        }
        if (suggestedFeeRate !== null && suggestedFeeRate < 0) {
            showFieldError('suggestedFeeRate', 'Suggested fee rate cannot be negative');
            return;
        }

        disableFormSubmit(true, addSupplierSubmitBtn);
        disableFormSubmit(true, addSupplierCancelBtn);

        $.ajax({
            type: 'POST',
            url: approvedSuppliersApi.baseUrl(),
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                supplierParticipantId: supplierParticipantId,
                suggestedDiscountRate: suggestedDiscountRate,
                suggestedFeeRate: suggestedFeeRate
            }),
            success: function () {
                addSupplierModal.modal('hide');
                displayToaster('Success', 'Supplier added to the approved list', 'success');
                approvedSuppliersApi.load();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to add the supplier. Please try again.');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, addSupplierSubmitBtn);
                disableFormSubmit(false, addSupplierCancelBtn);
            }
        });
    },

    remove: (entryId) => {
        $.ajax({
            type: 'DELETE',
            url: `${approvedSuppliersApi.baseUrl()}/${entryId}`,
            success: function () {
                displayToaster('Success', 'Supplier removed from the approved list', 'success');
                approvedSuppliersApi.load();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Failed to remove the supplier. Please try again.');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
};

const approvedSuppliersSetup = {
    bindUI: () => {
        approvedSuppliersSection = $('#approvedSuppliersSection');
        approvedSuppliersTableBody = $('#approvedSuppliersTableBody');
        addSupplierModal = $('#addSupplierModal');
        addSupplierForm = $('#addSupplierForm');
        supplierSelect = $('#supplierSelect');
        suggestedDiscountRateInput = $('#suggestedDiscountRate');
        suggestedFeeRateInput = $('#suggestedFeeRate');
        addSupplierSubmitBtn = $('#addSupplierSubmitBtn');
        addSupplierCancelBtn = $('#addSupplierCancelBtn');
    },

    // The picker lists every corporate client — unusable as a plain scroll-through select. Options are
    // AJAX-loaded per open (populateSupplierSelect), so the widget starts empty.
    initSupplierSelect: () => {
        if (!supplierSelect.length || supplierSelect[0].tomselect) {
            return;
        }
        new TomSelect('#supplierSelect', {
            placeholder: 'Search for a corporate by name…',
            allowEmptyOption: true,
            maxOptions: null,
            sortField: {field: 'text', direction: 'asc'}
        });
    },

    attachListeners: () => {
        // Fresh state every time the modal opens — a stale pick from a previous open would silently
        // list the wrong supplier.
        addSupplierModal.on('show.bs.modal', function () {
            approvedSuppliersHelpers.resetAddSupplierModal();
            approvedSuppliersApi.loadCandidates();
        });

        addSupplierForm.on('submit', function (e) {
            e.preventDefault();
            approvedSuppliersApi.add();
        });

        // Delegated — rows are re-rendered after every change
        approvedSuppliersTableBody.on('click', '.js-remove-supplier', function () {
            const entryId = $(this).data('entry-id');
            const supplierName = $(this).data('supplier-name');
            confirmationPrompt(() => approvedSuppliersApi.remove(entryId),
                'Remove this supplier?',
                `${supplierName} will no longer be able to submit invoices against this debtor. Invoices already in flight are not affected. You can add them again later.`);
        });
    }
};

$(document).ready(function () {
    approvedSuppliersSetup.bindUI();

    // The card (and modal) only render for a debtor-enabled corporate
    if (!approvedSuppliersSection.length) {
        return;
    }

    approvedSuppliersSetup.initSupplierSelect();
    approvedSuppliersSetup.attachListeners();
    approvedSuppliersApi.load();
});
