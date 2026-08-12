/**
 * Back Office STP Message Details Controller — standalone view of one MT103.
 * A page rather than a modal on purpose: the URL is pasteable into tickets and TrustLink
 * queries, and later STP actions (resend/repair) will grow on this screen.
 *
 * Layout tells the payment's story in three registers:
 *   - Hero: who is paying whom, how much, where it stands (the bank-receipt read).
 *   - Journey: the message's hops, SWIFT-gpi tracker style, fed by the event timeline.
 *   - MT103: annotated tag-by-tag for reading, raw for byte-exact comparison with TrustLink.
 * Every value on this page is upstream text — escapeHtml() everywhere, .text() for the raw lob.
 */
let currentMessage = null;

// :4: block tag meanings — the subset MT103 traffic actually carries. Unknown tags still render,
// just without a translation line.
const MT103_TAGS = {
    '20': "Sender's reference",
    '13C': 'Time indication',
    '23B': 'Bank operation code',
    '23E': 'Instruction code',
    '26T': 'Transaction type code',
    '32A': 'Value date / currency / amount',
    '33B': 'Instructed currency / amount',
    '36': 'Exchange rate',
    '50A': 'Ordering customer (sender)',
    '50F': 'Ordering customer (sender)',
    '50K': 'Ordering customer (sender)',
    '52A': 'Ordering institution (sender bank)',
    '52D': 'Ordering institution (sender bank)',
    '53B': "Sender's correspondent",
    '56A': 'Intermediary institution',
    '56D': 'Intermediary institution',
    '57A': 'Beneficiary bank',
    '57D': 'Beneficiary bank',
    '59': 'Beneficiary customer',
    '59A': 'Beneficiary customer',
    '70': 'Remittance information',
    '71A': 'Details of charges',
    '72': 'Sender to receiver information'
};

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
            copyToClipboard(isNullOrUndefined(currentMessage) ? '' : currentMessage.rawMessage)
                .then(function () {
                    displayToaster('Copied', 'The raw MT103 is on your clipboard', 'success');
                })
                .catch(function () {
                    displayToaster('Copy failed', 'Switch to the Raw view and copy the text manually', 'error');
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

        // Annotated <-> Raw: one is for reading, the other for byte-exact comparison.
        $('#mt103AnnotatedTab').on('click', function () {
            $('#mt103AnnotatedTab').addClass('active');
            $('#mt103RawTab').removeClass('active');
            toggleElementVisibility('messageAnnotated', true);
            toggleElementVisibility('messageRawWrapper');
        });
        $('#mt103RawTab').on('click', function () {
            $('#mt103RawTab').addClass('active');
            $('#mt103AnnotatedTab').removeClass('active');
            toggleElementVisibility('messageAnnotated');
            toggleElementVisibility('messageRawWrapper', true);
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
                // Information, not a control - a failed read stays silent rather than toasting on page open.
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
    hasText: (value) => !isNullOrUndefined(value) && String(value).trim() !== '',
    initials: (value) => {
        if (!helpers.hasText(value)) {
            return '?';
        }
        return String(value).trim().split(/\s+/).map(word => word[0]).slice(0, 2).join('').toUpperCase();
    },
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
    // Hero parties in MT103 order (:50K: -> :59:) - that IS the direction the money moves,
    // whether the message is inbound or outbound.
    renderParties: (message) => {
        const party = (tone, headline, person, account) => {
            const sub = [person, account].filter(helpers.hasText).map(escapeHtml).join(' · ');
            return `<div class="d-flex align-items-center gap-2">
                        <span class="avatar avatar-sm avatar-soft-${tone} avatar-circle">
                            <span class="avatar-initials">${escapeHtml(helpers.initials(headline))}</span>
                        </span>
                        <div>
                            <span class="d-block fw-semibold text-dark">${escapeHtml(headline)}</span>
                            ${sub === '' ? '' : `<span class="d-block small text-muted">${sub}</span>`}
                        </div>
                    </div>`;
        };

        const fromName = helpers.hasText(message.senderBankName) ? message.senderBankName
            : (helpers.hasText(message.senderName) ? message.senderName : 'Sender');
        const toName = helpers.hasText(message.beneficiaryBankName) ? message.beneficiaryBankName
            : (helpers.hasText(message.beneficiaryName) ? message.beneficiaryName : 'Beneficiary');

        $('#messageParties').html(
            party('secondary', fromName,
                    helpers.hasText(message.senderBankName) ? message.senderName : null, message.senderAccount)
            + '<i class="bi-arrow-right fs-3 text-muted"></i>'
            + party('primary', toName,
                    helpers.hasText(message.beneficiaryBankName) ? message.beneficiaryName : null,
                    message.beneficiaryAccount));
    },
    // The references other systems answer to, one click to copy. data-copy-value is set with
    // .attr() AFTER the HTML is parsed: escapeHtml() leaves quotes alone, so a quote inside an
    // attribute would otherwise break out of it.
    renderReferenceChips: (message) => {
        const chips = [
            ['Reference', message.paymentReference],
            ['UETR', message.systemReference],
            ['Settlement ref', message.settlementReference]
        ].filter(chip => helpers.hasText(chip[1]));

        const copyValues = chips.map(chip => String(chip[1]));
        $('#messageReferenceChips').html(chips.map(chip =>
            `<span class="badge bg-soft-secondary text-dark fw-normal">
                <span class="text-muted me-1">${escapeHtml(chip[0])}</span>
                <code>${escapeHtml(String(chip[1]))}</code>
                <a href="javascript:;" class="copy-id-btn link-secondary ms-1"
                   title="Copy ${escapeHtml(chip[0].toLowerCase())}"
                   aria-label="Copy ${escapeHtml(chip[0].toLowerCase())}"><i class="bi-clipboard"></i></a>
            </span>`).join(''));
        $('#messageReferenceChips .copy-id-btn').each(function (index) {
            $(this).attr('data-copy-value', copyValues[index]);
        });
    },
    // The journey rail (SWIFT-gpi tracker idiom): chronological top-to-bottom, one step per
    // timeline event. Tones mirror the status badges so the two always agree.
    journeyStepMeta: (eventType) => {
        switch (eventType) {
            case 'SETTLED':
                return {tone: 'success', icon: 'bi-check-lg'};
            case 'FAILED':
                return {tone: 'danger', icon: 'bi-x-lg'};
            case 'ERROR':
                return {tone: 'danger', icon: 'bi-exclamation-lg'};
            case 'SUBMITTED':
                return {tone: 'info', icon: 'bi-send'};
            case 'RESEND_QUEUED':
            case 'REPROCESS_QUEUED':
                return {tone: 'warning', icon: 'bi-arrow-repeat'};
            case 'REPAIRED':
                return {tone: 'info', icon: 'bi-wrench-adjustable'};
            default:
                return {tone: 'secondary', icon: 'bi-plus-lg'};
        }
    },
    // A repair event carries before/after JSON snapshots - the checker-facing diff. Parsed
    // defensively: malformed JSON renders nothing rather than breaking the page.
    eventDiffTable: (event) => {
        if (isNullOrUndefined(event.beforeValues) || isNullOrUndefined(event.afterValues)) {
            return '';
        }
        let before, after;
        try {
            before = JSON.parse(event.beforeValues);
            after = JSON.parse(event.afterValues);
        } catch (e) {
            return '';
        }
        const rows = Object.keys(after).map(function (field) {
            const was = isNullOrUndefined(before[field]) ? '-' : String(before[field]);
            const now = isNullOrUndefined(after[field]) ? '-' : String(after[field]);
            return `<tr>
                        <td class="text-muted">${escapeHtml(helpers.humanize(field))}</td>
                        <td>${escapeHtml(was)}</td>
                        <td>${escapeHtml(now)}</td>
                    </tr>`;
        }).join('');
        return `<div class="table-responsive mt-2">
                    <table class="table table-sm table-borderless small mb-0">
                        <thead><tr><th></th><th class="text-muted">Before</th><th class="text-muted">After</th></tr></thead>
                        <tbody>${rows}</tbody>
                    </table>
                </div>`;
    },
    renderJourney: (eventList) => {
        // Empty is normal for messages created before the timeline existed - events are not backfilled.
        if (isNullOrUndefined(eventList) || eventList.length === 0) {
            toggleElementVisibility('messageJourney');
            toggleElementVisibility('messageJourneyEmpty', true);
            return;
        }
        toggleElementVisibility('messageJourneyEmpty');
        toggleElementVisibility('messageJourney', true);

        $('#messageJourney').html(eventList.map(function (event) {
            const meta = helpers.journeyStepMeta(event.eventType);
            const time = isNullOrUndefined(event.created)
                ? '' : moment(event.created).format("DD MMM YYYY HH:mm");

            // Maker/checker line only when someone acted - system events carry neither.
            const people = [];
            if (helpers.hasText(event.actor)) {
                people.push(`Requested by ${escapeHtml(event.actor)}`);
            }
            if (helpers.hasText(event.checker)) {
                people.push(`Approved by ${escapeHtml(event.checker)}`);
            }

            return `<li class="step-item">
                        <div class="step-content-wrapper">
                            <span class="step-icon step-icon-xs step-icon-soft-${meta.tone}">
                                <i class="${meta.icon}"></i>
                            </span>
                            <div class="step-content">
                                <div class="d-flex justify-content-between align-items-center gap-3">
                                    <h5 class="mb-0">${escapeHtml(helpers.humanize(event.eventType))}</h5>
                                    <span class="text-muted small text-nowrap">${escapeHtml(time)}</span>
                                </div>
                                ${helpers.hasText(event.details)
                                        ? `<p class="text-dark small mb-0">${escapeHtml(event.details)}</p>` : ''}
                                ${people.length === 0
                                        ? '' : `<p class="text-muted small mb-0">${people.join(' · ')}</p>`}
                                ${helpers.eventDiffTable(event)}
                            </div>
                        </div>
                    </li>`;
        }).join(''));
    },
    // Annotated MT103: block headers, the UETR, then each :4: tag with its meaning. Returns null
    // when the text does not parse as an MT103 - the caller then falls back to the raw view.
    parseMt103: (raw) => {
        try {
            const rows = [];
            const basicHeader = raw.match(/\{1:([^}]*)\}/);
            if (basicHeader) {
                rows.push({tag: '{1:}', label: 'Basic header — sending institution', value: basicHeader[1]});
            }
            const appHeader = raw.match(/\{2:([^}]*)\}/);
            if (appHeader) {
                rows.push({tag: '{2:}', label: 'Application header — message type / receiver', value: appHeader[1]});
            }
            const uetr = raw.match(/\{121:([^}]*)\}/);
            if (uetr) {
                rows.push({tag: '{121:}', label: 'UETR — unique end-to-end transaction reference', value: uetr[1]});
            }

            const textBlock = raw.match(/\{4:\s*([\s\S]*?)-\}/);
            if (textBlock) {
                let current = null;
                textBlock[1].split(/\r?\n/).forEach(function (line) {
                    const tagged = line.match(/^:([0-9]{2}[A-Z]?):(.*)$/);
                    if (tagged) {
                        if (current) {
                            rows.push(current);
                        }
                        current = {tag: `:${tagged[1]}:`, label: MT103_TAGS[tagged[1]] || '', value: tagged[2]};
                    } else if (current && line.trim() !== '') {
                        // Continuation lines belong to the tag above (35-char wrapped fields).
                        current.value += '\n' + line;
                    }
                });
                if (current) {
                    rows.push(current);
                }
            }
            return rows.length > 0 ? rows : null;
        } catch (e) {
            return null;
        }
    },
    renderMt103: (message) => {
        const hasRawMessage = helpers.hasText(message.rawMessage);
        toggleElementVisibility('rawMessageActions', hasRawMessage);

        // .text() on purpose: the raw MT103 is attacker-influenced upstream content.
        $('#messageRawMessage').text(hasRawMessage
            ? message.rawMessage : 'The raw message was not stored for this message.');

        const annotated = hasRawMessage ? helpers.parseMt103(message.rawMessage) : null;
        if (isNullOrUndefined(annotated)) {
            // Nothing to annotate - show the raw pane alone, no toggle to a dead tab.
            toggleElementVisibility('mt103ViewToggle');
            toggleElementVisibility('messageAnnotated');
            toggleElementVisibility('messageRawWrapper', true);
            return;
        }

        $('#messageAnnotated').html(annotated.map(row =>
            `<li class="list-group-item py-2">
                <div class="d-flex gap-3">
                    <code class="text-nowrap">${escapeHtml(row.tag)}</code>
                    <div class="flex-grow-1 min-w-0">
                        ${row.label === '' ? ''
                            : `<span class="d-block small text-muted">${escapeHtml(row.label)}</span>`}
                        <span class="d-block text-dark"
                              style="white-space: pre-wrap; word-break: break-word;">${escapeHtml(row.value)}</span>
                    </div>
                </div>
            </li>`).join(''));

        toggleElementVisibility('mt103ViewToggle', true);
        toggleElementVisibility('messageAnnotated', true);
        toggleElementVisibility('messageRawWrapper');
    },
    renderMessage: (message) => {
        if (isNullOrUndefined(message)) {
            helpers.showError('That STP message could not be found.');
            displayToaster('Request failed', 'That STP message could not be found.', 'error');
            return;
        }

        currentMessage = message;

        $('#messageReference').text(message.paymentReference || message.id);

        // Hero: parties, amount, badges, reference chips.
        helpers.renderParties(message);
        $('#messageAmount').text(isNullOrUndefined(message.amount)
            ? '' : formatAmount(message.amount, message.currency));
        const received = isNullOrUndefined(message.created)
            ? '' : `<span class="ms-2 text-muted small"><i class="bi-calendar-week"></i> ${moment(message.created).format("DD MMM YYYY HH:mm")}</span>`;
        $('#messageBadges').html(helpers.statusBadge(message.status) + helpers.directionBadge(message.direction) + received);
        helpers.renderReferenceChips(message);

        // A held outbound payment should say so - this is the "where is this payment?" answer.
        if (message.direction === 'OUTBOUND' && message.status === 'PENDING') {
            events.loadHeldNotice();
        }

        helpers.renderJourney(message.events);
        helpers.renderMt103(message);

        // Everything else, grouped the way a payments person reads an MT103. EMPTY FIELDS ARE
        // SKIPPED and short fields sit TWO to a row (the label-over-value idiom detail pages use
        // elsewhere) - completeness without the noise or the scroll. Long free-text fields
        // (narration, addresses, response text) take a full row so they never squash. Each
        // field's copy target is the RAW value (what other systems accept), not the display
        // formatting. References live in the hero chips, not here.
        // Field shape: [label, displayValue, rawCopyValue|null, wide?]
        const groups = [
            ['Payment', [
                ['Value date', isNullOrUndefined(message.valueDate) ? null : moment(message.valueDate).format("DD MMM YYYY"), message.valueDate],
                ['Message type', message.messageType],
                ['Type', helpers.humanize(message.type)],
                ['Bank operation code', message.bankOperationCode],
                ['Details of charges', message.detailsOfCharges],
                ['Narration', message.paymentNarration, null, true]
            ]],
            ['Sender', [
                ['Name', message.senderName],
                ['Account', message.senderAccount],
                ['Bank', message.senderBankName],
                ['Bank BIC', message.senderBankSwiftCode],
                ['Address', message.senderAddress, null, true]
            ]],
            ['Beneficiary', [
                ['Name', message.beneficiaryName],
                ['Account', message.beneficiaryAccount],
                ['Bank', message.beneficiaryBankName],
                ['Bank BIC', message.beneficiaryBankSwiftCode],
                ['Address', message.beneficiaryAddress, null, true]
            ]],
            ['Processing', [
                ['Response code', message.responseCode],
                ['File name', message.fileName],
                ['Received', isNullOrUndefined(message.created) ? null : moment(message.created).format("DD MMM YYYY HH:mm")],
                ['Response', message.responseDescription, null, true]
            ]]
        ];

        const copyValues = [];
        const rows = groups.map(function (group) {
            const cells = group[1]
                    .filter(field => helpers.hasText(field[1]))
                    .map(function (field) {
                        copyValues.push(String(field.length > 2 && !isNullOrUndefined(field[2]) ? field[2] : field[1]));
                        return `<div class="${field[3] === true ? 'col-12' : 'col-sm-6'}">
                                    <span class="text-secondary d-block small">${escapeHtml(field[0])}</span>
                                    <span class="text-dark">${escapeHtml(String(field[1]))}<a href="javascript:;"
                                        class="copy-id-btn link-secondary ms-2"
                                        title="Copy ${escapeHtml(field[0].toLowerCase())}"
                                        aria-label="Copy ${escapeHtml(field[0].toLowerCase())}"><i class="bi-clipboard"></i></a></span>
                                </div>`;
                    }).join('');

            if (cells === '') {
                return '';
            }
            return `<li class="list-group-item bg-light">
                        <span class="text-cap small mb-0">${escapeHtml(group[0])}</span>
                    </li>
                    <li class="list-group-item">
                        <div class="row g-3">${cells}</div>
                    </li>`;
        }).join('');

        $('#messageFields').html(rows);
        $('#messageFields .copy-id-btn').each(function (index) {
            $(this).attr('data-copy-value', copyValues[index]);
        });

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
