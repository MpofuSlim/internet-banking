/**
 * Back Office STP Entry Details Controller — standalone read-only view of one MT103.
 * A page rather than a modal on purpose: the URL is pasteable into tickets and TrustLink
 * queries, and later STP actions (resend/repair) will grow on this screen.
 */
let currentEntry = null;

const setup = {
    loadData: () => {
        // /back-office/stp/entries/{entryId} — the id is the last path segment.
        const segments = window.location.pathname.split('/').filter(segment => segment !== '');
        events.loadEntry(segments[segments.length - 1]);
    },
    onClickEvents: () => {
        // Dedicated handler (not .copy-id-btn): the shared handler toasts the copied value, and a
        // whole MT103 in a toast is noise.
        $('#copyRawMessageBtn').on('click', function () {
            copyToClipboard($('#entryRawMessage').text())
                .then(function () {
                    displayToaster('Copied', 'The raw MT103 is on your clipboard', 'success');
                })
                .catch(function () {
                    displayToaster('Copy failed', 'Select the message text and copy it manually', 'error');
                });
        });

        // Download the message exactly as exchanged with TrustLink, under the exact file name that
        // crossed the pickup path - so what ops sends their support desk matches what TrustLink saw.
        $('#downloadRawMessageBtn').on('click', function () {
            if (isNullOrUndefined(currentEntry) || isNullOrUndefined(currentEntry.rawMessage)) {
                displayToaster('Download failed', 'The raw message was not stored for this entry', 'error');
                return;
            }

            const filename = !isNullOrUndefined(currentEntry.fileName) && currentEntry.fileName.trim() !== ''
                ? currentEntry.fileName
                : `${currentEntry.paymentReference || currentEntry.id}.txt`;

            const blob = new Blob([currentEntry.rawMessage], {type: 'text/plain;charset=utf-8'});
            const url = URL.createObjectURL(blob);
            const link = document.createElement('a');
            link.href = url;
            link.download = filename;
            document.body.appendChild(link);
            link.click();
            document.body.removeChild(link);
            URL.revokeObjectURL(url);
        });
    }
}

const events = {
    loadHeldNotice: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/stp/entries/business-day-status',
            success: function (status) {
                // Only a closed gate makes a PENDING outbound message "held" - on a business day it
                // is simply queued for the next poller run and needs no banner.
                if (isNullOrUndefined(status) || status.businessDay !== false) {
                    return;
                }
                const reason = isNullOrUndefined(status.holidayName) ? '' : ` — ${status.holidayName}`;
                const releaseDay = isNullOrUndefined(status.nextBusinessDay)
                    ? 'the next business day'
                    : moment(status.nextBusinessDay).format("DD MMM YYYY");
                $('#heldNoticeText')
                    .text(`Outbound RTGS is held${reason}. This payment is queued and releases on ${releaseDay}.`);
                toggleElementVisibility('heldNotice', true);
            },
            error: function () {
                // Information, not a control - a failed read stays silent.
            }
        });
    },
    loadEntry: (entryId) => {
        $.ajax({
            type: 'GET',
            url: `/api/back-office/stp/entries/${encodeURIComponent(entryId)}`,
            success: function (response) {
                helpers.renderEntry(response);
            },
            error: function (xhr) {
                toggleElementVisibility('entryLoading');
                const message = getSafeErrorMessage(xhr, 'Something went wrong loading the STP entry');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
}

const helpers = {
    humanize: (value) => isNullOrUndefined(value) ? '' : value.replaceAll('_', ' '),
    directionBadge: (direction) => {
        if (isNullOrUndefined(direction)) {
            return '';
        }
        const tone = direction === 'INBOUND' ? 'info' : 'primary';
        return `<span class="badge bg-soft-${tone} text-${tone} ms-2">
                <span class="legend-indicator bg-${tone}"></span>${escapeHtml(helpers.humanize(direction))}</span>`;
    },
    statusBadge: (status) => {
        if (isNullOrUndefined(status)) {
            return '';
        }

        // SUBMITTED is the normal outbound terminal in this release - the MT file has been handed to
        // TrustLink and nothing more is expected back - so it reads as delivery, not as limbo grey.
        let tone = 'secondary';
        if (status === 'SETTLED' || status === 'COMPLETED') {
            tone = 'success';
        } else if (status === 'SUBMITTED') {
            tone = 'info';
        } else if (status === 'FAILED' || status === 'ERROR' || status === 'REJECTED') {
            tone = 'danger';
        } else if (status === 'PENDING' || status === 'PROCESSING') {
            tone = 'warning';
        }

        return `<span class="badge bg-soft-${tone} text-${tone}">
                <span class="legend-indicator bg-${tone}"></span>${escapeHtml(helpers.humanize(status))}</span>`;
    },
    renderEntry: (entry) => {
        if (isNullOrUndefined(entry)) {
            toggleElementVisibility('entryLoading');
            displayToaster('Request failed', 'That STP entry could not be found', 'error');
            return;
        }

        currentEntry = entry;

        $('#entryReference').text(entry.paymentReference || entry.id);

        // Status, direction and received date ride the card header - the rtgs-details idiom.
        const received = isNullOrUndefined(entry.created)
            ? '' : `<span class="ms-2"><i class="bi-calendar-week"></i> ${moment(entry.created).format("DD MMM YYYY HH:mm")}</span>`;
        $('#entryBadges').html(helpers.statusBadge(entry.status) + helpers.directionBadge(entry.direction) + received);

        // A held outbound payment should say so - this is the "where is this payment?" answer.
        if (entry.direction === 'OUTBOUND' && entry.status === 'PENDING') {
            events.loadHeldNotice();
        }

        // Grouped the way a payments person reads an MT103: what moved, under which references,
        // between which parties, and how our side processed it. Each field's copy target is the RAW
        // value (what other systems accept), not the display formatting.
        const groups = [
            ['Payment', [
                ['Value date', isNullOrUndefined(entry.valueDate) ? null : moment(entry.valueDate).format("DD MMM YYYY"), entry.valueDate],
                ['Message type', entry.messageType],
                ['Type', helpers.humanize(entry.type)],
                ['Bank operation code', entry.bankOperationCode],
                ['Details of charges', entry.detailsOfCharges],
                ['Narration', entry.paymentNarration]
            ]],
            ['References', [
                ['Payment reference', entry.paymentReference],
                ['System reference', entry.systemReference],
                ['Settlement reference', entry.settlementReference]
            ]],
            ['Sender', [
                ['Name', entry.senderName],
                ['Account', entry.senderAccount],
                ['Address', entry.senderAddress],
                ['Bank', entry.senderBankName],
                ['Bank BIC', entry.senderBankSwiftCode]
            ]],
            ['Beneficiary', [
                ['Name', entry.beneficiaryName],
                ['Account', entry.beneficiaryAccount],
                ['Address', entry.beneficiaryAddress],
                ['Bank', entry.beneficiaryBankName],
                ['Bank BIC', entry.beneficiaryBankSwiftCode]
            ]],
            ['Processing', [
                ['Direction', helpers.humanize(entry.direction)],
                ['Status', helpers.humanize(entry.status)],
                ['Response code', entry.responseCode],
                ['Response', entry.responseDescription],
                ['File name', entry.fileName],
                ['Received', isNullOrUndefined(entry.created) ? null : moment(entry.created).format("DD MMM YYYY HH:mm")]
            ]]
        ];

        // Everything here is upstream text — escape every value, never the raw field.
        const rows = groups.map(function (group) {
            const header = `<li class="list-group-item bg-light">
                                <span class="text-cap small mb-0">${escapeHtml(group[0])}</span>
                            </li>`;

            const items = group[1].map(function (field) {
                if (isNullOrUndefined(field[1]) || String(field[1]).trim() === '') {
                    return `<li class="list-group-item text-dark">
                                <div class="d-flex justify-content-between align-items-center gap-3">
                                    <span>${escapeHtml(field[0])}</span>
                                    <span class="text-muted">-</span>
                                </div>
                            </li>`;
                }

                // Third element = raw copy value when display differs from it (amounts, dates).
                const copyValue = String(field.length > 2 && !isNullOrUndefined(field[2]) ? field[2] : field[1]);
                return `<li class="list-group-item text-dark">
                            <div class="d-flex justify-content-between align-items-center gap-3">
                                <span>${escapeHtml(field[0])}</span>
                                <span class="text-end">${escapeHtml(String(field[1]))}<a href="javascript:;"
                                    class="copy-id-btn link-secondary ms-2"
                                    data-copy-value="${escapeHtml(copyValue)}"
                                    title="Copy ${escapeHtml(field[0].toLowerCase())}"
                                    aria-label="Copy ${escapeHtml(field[0].toLowerCase())}"><i class="bi-clipboard"></i></a></span>
                            </div>
                        </li>`;
            }).join('');

            return header + items;
        }).join('');

        // The family signature on money pages: amount closes the list as the emphasised row
        // (see rtgs-details.html) rather than hiding mid-list.
        const amountRow = isNullOrUndefined(entry.amount) ? '' :
            `<li class="list-group-item list-group-item-light text-dark">
                <div class="d-flex justify-content-between align-items-center gap-3">
                    <strong>Amount</strong>
                    <strong>${escapeHtml(formatAmount(entry.amount, entry.currency))}<a href="javascript:;"
                        class="copy-id-btn link-secondary ms-2" data-copy-value="${escapeHtml(String(entry.amount))}"
                        title="Copy amount" aria-label="Copy amount"><i class="bi-clipboard"></i></a></strong>
                </div>
            </li>`;

        $('#entryFields').html(rows + amountRow);

        // .text() on purpose: the raw MT103 is attacker-influenced upstream content.
        const hasRawMessage = !isNullOrUndefined(entry.rawMessage) && String(entry.rawMessage).trim() !== '';
        $('#entryRawMessage').text(hasRawMessage
            ? entry.rawMessage : 'The raw message was not stored for this entry.');
        toggleElementVisibility('rawMessageActions', hasRawMessage);

        toggleElementVisibility('entryLoading');
        toggleElementVisibility('entryDetails', true);
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.onClickEvents();
    setup.loadData();
});
