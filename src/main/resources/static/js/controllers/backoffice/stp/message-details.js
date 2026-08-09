/**
 * Back Office STP Message Details Controller — standalone read-only view of one MT103.
 * A page rather than a modal on purpose: the URL is pasteable into tickets and TrustLink
 * queries, and later STP actions (resend/repair) will grow on this screen.
 */
let currentMessage = null;

const setup = {
    loadData: () => {
        // /back-office/stp/messages/{messageId} — the id is the last path segment.
        const segments = window.location.pathname.split('/').filter(segment => segment !== '');
        events.loadMessage(segments[segments.length - 1]);
    },
    onClickEvents: () => {
        // Dedicated handler (not .copy-id-btn): the shared handler toasts the copied value, and a
        // whole MT103 in a toast is noise.
        $('#copyRawMessageBtn').on('click', function () {
            copyToClipboard($('#messageRawMessage').text())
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
            if (isNullOrUndefined(currentMessage) || isNullOrUndefined(currentMessage.rawMessage)) {
                displayToaster('Download failed', 'The raw message was not stored for this message', 'error');
                return;
            }

            const filename = !isNullOrUndefined(currentMessage.fileName) && currentMessage.fileName.trim() !== ''
                ? currentMessage.fileName
                : `${currentMessage.paymentReference || currentMessage.id}.txt`;

            const blob = new Blob([currentMessage.rawMessage], {type: 'text/plain;charset=utf-8'});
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
            url: '/api/back-office/stp/messages/business-day-status',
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
    loadMessage: (messageId) => {
        $.ajax({
            type: 'GET',
            url: `/api/back-office/stp/messages/${encodeURIComponent(messageId)}`,
            success: function (response) {
                helpers.renderMessage(response);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong loading the STP message');
                helpers.showError(message);
                displayToaster('Request failed', message, 'error');
            }
        });
    }
}

const helpers = {
    // A persistent panel, not just a toast: a bad or stale link would otherwise leave a blank page
    // once the toast auto-dismisses, with nothing to explain why.
    showError: (message) => {
        toggleElementVisibility('messageLoading');
        toggleElementVisibility('messageDetails');
        $('#messageErrorText').text(message);
        toggleElementVisibility('messageError', true);
    },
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
    renderMessage: (message) => {
        if (isNullOrUndefined(message)) {
            helpers.showError('That STP message could not be found.');
            displayToaster('Request failed', 'That STP message could not be found.', 'error');
            return;
        }

        currentMessage = message;

        $('#messageReference').text(message.paymentReference || message.id);

        // Status, direction and received date ride the card header - the rtgs-details idiom.
        const received = isNullOrUndefined(message.created)
            ? '' : `<span class="ms-2"><i class="bi-calendar-week"></i> ${moment(message.created).format("DD MMM YYYY HH:mm")}</span>`;
        $('#messageBadges').html(helpers.statusBadge(message.status) + helpers.directionBadge(message.direction) + received);

        // A held outbound payment should say so - this is the "where is this payment?" answer.
        if (message.direction === 'OUTBOUND' && message.status === 'PENDING') {
            events.loadHeldNotice();
        }

        // Grouped the way a payments person reads an MT103: what moved, under which references,
        // between which parties, and how our side processed it. Each field's copy target is the RAW
        // value (what other systems accept), not the display formatting.
        const groups = [
            ['Payment', [
                ['Value date', isNullOrUndefined(message.valueDate) ? null : moment(message.valueDate).format("DD MMM YYYY"), message.valueDate],
                ['Message type', message.messageType],
                ['Type', helpers.humanize(message.type)],
                ['Bank operation code', message.bankOperationCode],
                ['Details of charges', message.detailsOfCharges],
                ['Narration', message.paymentNarration]
            ]],
            ['References', [
                ['Payment reference', message.paymentReference],
                ['System reference', message.systemReference],
                ['Settlement reference', message.settlementReference]
            ]],
            ['Sender', [
                ['Name', message.senderName],
                ['Account', message.senderAccount],
                ['Address', message.senderAddress],
                ['Bank', message.senderBankName],
                ['Bank BIC', message.senderBankSwiftCode]
            ]],
            ['Beneficiary', [
                ['Name', message.beneficiaryName],
                ['Account', message.beneficiaryAccount],
                ['Address', message.beneficiaryAddress],
                ['Bank', message.beneficiaryBankName],
                ['Bank BIC', message.beneficiaryBankSwiftCode]
            ]],
            ['Processing', [
                ['Direction', helpers.humanize(message.direction)],
                ['Status', helpers.humanize(message.status)],
                ['Response code', message.responseCode],
                ['Response', message.responseDescription],
                ['File name', message.fileName],
                ['Received', isNullOrUndefined(message.created) ? null : moment(message.created).format("DD MMM YYYY HH:mm")]
            ]]
        ];

        // Everything here is upstream text — escape every value, never the raw field. Copy values
        // are NOT written into the markup: escapeHtml() covers element text but leaves quotes alone,
        // so a quote in an MT103 field inside data-copy-value="…" would break out of the attribute.
        // They are collected here and set with .attr() after the HTML is parsed, in DOM order.
        const copyValues = [];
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
                copyValues.push(String(field.length > 2 && !isNullOrUndefined(field[2]) ? field[2] : field[1]));
                return `<li class="list-group-item text-dark">
                            <div class="d-flex justify-content-between align-items-center gap-3">
                                <span>${escapeHtml(field[0])}</span>
                                <span class="text-end">${escapeHtml(String(field[1]))}<a href="javascript:;"
                                    class="copy-id-btn link-secondary ms-2"
                                    title="Copy ${escapeHtml(field[0].toLowerCase())}"
                                    aria-label="Copy ${escapeHtml(field[0].toLowerCase())}"><i class="bi-clipboard"></i></a></span>
                            </div>
                        </li>`;
            }).join('');

            return header + items;
        }).join('');

        // The family signature on money pages: amount closes the list as the emphasised row
        // (see rtgs-details.html) rather than hiding mid-list.
        let amountRow = '';
        if (!isNullOrUndefined(message.amount)) {
            copyValues.push(String(message.amount));
            amountRow =
                `<li class="list-group-item list-group-item-light text-dark">
                    <div class="d-flex justify-content-between align-items-center gap-3">
                        <strong>Amount</strong>
                        <strong>${escapeHtml(formatAmount(message.amount, message.currency))}<a href="javascript:;"
                            class="copy-id-btn link-secondary ms-2"
                            title="Copy amount" aria-label="Copy amount"><i class="bi-clipboard"></i></a></strong>
                    </div>
                </li>`;
        }

        $('#messageFields').html(rows + amountRow);
        $('#messageFields .copy-id-btn').each(function (index) {
            $(this).attr('data-copy-value', copyValues[index]);
        });

        // .text() on purpose: the raw MT103 is attacker-influenced upstream content.
        const hasRawMessage = !isNullOrUndefined(message.rawMessage) && String(message.rawMessage).trim() !== '';
        $('#messageRawMessage').text(hasRawMessage
            ? message.rawMessage : 'The raw message was not stored for this message.');
        toggleElementVisibility('rawMessageActions', hasRawMessage);

        toggleElementVisibility('messageLoading');
        toggleElementVisibility('messageError');
        toggleElementVisibility('messageDetails', true);
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.onClickEvents();
    setup.loadData();
});
