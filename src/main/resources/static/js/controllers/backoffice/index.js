// Back-office dashboard — role-aware operational overview. Every card exists in
// the DOM only when its sec:authorize gate rendered it, and each loads from the
// API that already backs its full page, so route security carries over:
//   RTGS Review   -> /api/back-office/transactions/rtgs (count per status)
//   batches       -> /api/back-office/batch/paginated      (most recent 100)
//   transactions  -> /api/back-office/transactions/paginated (most recent 100)
//   corporates    -> /api/back-office/client/CORPORATE/paginated (count only)
//   unconfirmed payments -> /api/back-office/transactions/wallet-outcomes/count (pulse chip only, no card)
//   rates         -> /api/exchange-rates
// Cards fail independently — one upstream being down degrades one card, not the
// page. When every visible card settles, the pulse strip renders one verdict
// plus attention chips deep-linking to the page that fixes each item.

const REFRESH_EVERY_MS = 60000;

// TranStatus partitioning for the recent-window cards. Anything not terminal
// is treated as in flight.
const SUCCESS_STATES = ['COMPLETED'];
const FAILED_STATES = ['ERROR', 'ABORTED', 'BULK_DEBIT_FAILED', 'EXPIRED'];
const CLOSED_STATES = ['REJECTED', 'CANCELLED'];

// Per-card findings feeding the pulse strip. null = card absent (role) or its
// source failed — those are simply left out of the verdict.
const pulse = { rtgs: null, batches: null, transactions: null, telegraphicTransfer: null, invoiceDiscounting: null,
    clientChanges: null, walletOutcomes: null };

const setup = {
    bindUI: () => {
        setup.stampHeader();
        setup.trackTheme();
    },

    // Re-stamped on every refresh tick so a dashboard left open overnight
    // doesn't greet tomorrow's shift with yesterday's date.
    stampHeader: () => {
        const now = moment();
        const hour = now.hour();
        $('#dashGreeting').text(hour < 12 ? 'Good morning' : hour < 17 ? 'Good afternoon' : 'Good evening');
        $('#dashDateLine').text(now.format('dddd, DD MMM YYYY'));
        $('#dashRefreshNote').html('<i class="bi-arrow-repeat me-1"></i>updated ' + now.format('HH:mm:ss'));
    },

    // Dark mode swaps stylesheets without marking <html>, so custom.css has no
    // selector to hang per-theme overrides on. Mirror the active appearance onto
    // a class and keep it in sync with the theme switcher.
    trackTheme: () => {
        const apply = (theme) => $('html').toggleClass('dash-theme-dark', theme === 'dark');
        if (typeof HSThemeAppearance !== 'undefined') {
            apply(HSThemeAppearance.getAppearance());
        }
        window.addEventListener('on-hs-appearance-change', e => apply(e.detail));
    },

    loadData: () => {
        const loads = [
            events.loadRtgsQueue(),
            events.loadBatches(),
            events.loadTransactions(),
            events.loadCorporates(),
            events.loadTtQueue(),
            events.loadInvoiceDiscounting(),
            events.loadClientChanges(),
            events.loadWalletOutcomes(),
            events.loadRates()
        ];
        // allSettled-style: $.when is fail-fast on rejection, which would render
        // the pulse before slower cards answer — convert failures to resolutions
        // (each load's own error handler already degraded its card).
        const settled = (p) => p ? p.then(null, () => $.Deferred().resolve()) : null;
        $.when.apply($, loads.map(settled)).always(events.renderPulse);
    },

    autoRefresh: () => {
        setInterval(() => {
            // Skip background tabs — refreshing unseen numbers would only keep
            // the session alive and fight the expiry warning.
            if (document.hidden) return;
            setup.loadData();
            setup.stampHeader();
        }, REFRESH_EVERY_MS);
    }
};

const events = {

    // ---------- RTGS review queue ----------

    loadRtgsQueue: () => {
        if (!$('#rtgsCard').length) return null;
        // recordsTotal with a status filter is an exact, uncapped count — one
        // cheap length=1 call per status beats fetching pages to count rows.
        const countFor = (status, params) => $.ajax({
            url: '/api/back-office/transactions/rtgs',
            data: $.extend({ draw: 1, start: 0, length: 1, status: status }, params)
        });
        // Awaiting-review and pending are live backlogs, so their all-time counts
        // ARE the queue. Submitted is a flow-through state — unscoped it counts
        // every transaction ever sent, so restrict it to today's activity.
        // The service ignores the range unless BOTH bounds are present.
        const today = moment().format('YYYY-MM-DD');
        return $.when(countFor('PENDING_REVIEW'), countFor('PENDING'),
                countFor('SUBMITTED', { fromDate: today, toDate: today }))
            .done((review, pending, submitted) => {
                // A 200 is not enough — the terms interceptor (and anything else
                // that redirects) answers API calls with the HTML of "/". Only a
                // real DataTable shape counts as the source being up.
                if (typeof review[0].recordsTotal !== 'number') {
                    events.markSectionUnavailable(['rtgsCard']);
                    pulse.rtgs = null;
                    return;
                }
                events.markSectionAvailable('rtgsCard');
                // $.when wraps each result as [data, statusText, jqXHR]
                events.renderRtgsCard(review[0].recordsTotal, pending[0].recordsTotal, submitted[0].recordsTotal);
                pulse.rtgs = { awaitingReview: review[0].recordsTotal };
            })
            .fail(() => {
                events.markSectionUnavailable(['rtgsCard']);
                pulse.rtgs = null;
            });
    },

    renderRtgsCard: (awaitingReview, pending, submitted) => {
        const $card = $('#rtgsCard');
        helper.countTo($card.find('.js-value'), awaitingReview);
        // Not .text-warning — the theme's warning amber is too pale for a headline.
        // text-dark must come OFF when the attention tone goes on: custom.css loads
        // before theme.min.css, so the theme's !important would win a class fight.
        $card.find('.js-value')
            .toggleClass('dash-num-attention', awaitingReview > 0)
            .toggleClass('text-dark', awaitingReview === 0);
        $card.find('.js-footnote').empty()
            .append('<span class="legend-indicator bg-info"></span>').append(document.createTextNode(pending + ' pending · '))
            .append('<span class="legend-indicator bg-success ms-1"></span>').append(document.createTextNode(submitted + ' sent to Trustlink today'));
    },

    // ---------- telegraphic transfers ----------

    loadTtQueue: () => {
        if (!$('#telegraphicTransferCard').length) return null;
        // Same exact-count trick as RTGS: recordsTotal with a status filter. Both
        // states are live backlogs, so their all-time counts ARE the queue.
        const countFor = (status) => $.ajax({
            url: '/api/back-office/transactions/telegraphic-transfer',
            data: { draw: 1, start: 0, length: 1, status: status }
        });
        return $.when(countFor('PENDING_PROCESSING'), countFor('PENDING_APPROVAL'))
            .done((processing, approval) => {
                if (typeof processing[0].recordsTotal !== 'number') {
                    events.markSectionUnavailable(['telegraphicTransferCard']);
                    pulse.telegraphicTransfer = null;
                    return;
                }
                events.markSectionAvailable('telegraphicTransferCard');
                events.renderTtCard(processing[0].recordsTotal, approval[0].recordsTotal);
                pulse.telegraphicTransfer = { awaiting: processing[0].recordsTotal + approval[0].recordsTotal };
            })
            .fail(() => {
                events.markSectionUnavailable(['telegraphicTransferCard']);
                pulse.telegraphicTransfer = null;
            });
    },

    renderTtCard: (processing, approval) => {
        const $card = $('#telegraphicTransferCard');
        const total = processing + approval;
        helper.countTo($card.find('.js-value'), total);
        $card.find('.js-value')
            .toggleClass('dash-num-attention', total > 0)
            .toggleClass('text-dark', total === 0);
        $card.find('.js-footnote').empty()
            .append('<span class="legend-indicator bg-warning"></span>').append(document.createTextNode(processing + ' to process · '))
            .append('<span class="legend-indicator bg-info ms-1"></span>').append(document.createTextNode(approval + ' to approve'));
    },

    // ---------- unconfirmed payments (wallet transfers and utility payments) ----------

    // A chip, not a card: the number is only ever "something needs settling", and the queue page says the
    // rest. The hidden #walletOutcomesGate marker stands in for a card's sec:authorize gate.
    loadWalletOutcomes: () => {
        if (!$('#walletOutcomesGate').length) return null;
        return $.ajax({url: '/api/back-office/transactions/wallet-outcomes/count'})
            .done((count) => {
                pulse.walletOutcomes = isNullOrUndefined(count) ? null : { awaiting: Number(count) };
            })
            .fail(() => {
                pulse.walletOutcomes = null;
            });
    },

    // ---------- invoice discounting ----------

    loadInvoiceDiscounting: () => {
        if (!$('#invoiceDiscountingCard').length) return null;
        // Purpose-built count endpoints here rather than the RTGS/TT recordsTotal trick —
        // this desk already exposes them, and they are cheaper than a paged list query.
        const countFor = (path) => $.ajax({url: '/api/back-office/invoice-discounting/' + path + '/count'});
        return $.when(countFor('pending-review'), countFor('pending-approval'), countFor('needs-attention'))
            .done((review, approval, attention) => {
                if (typeof review[0] !== 'number') {
                    events.markSectionUnavailable(['invoiceDiscountingCard']);
                    pulse.invoiceDiscounting = null;
                    return;
                }
                events.markSectionAvailable('invoiceDiscountingCard');
                events.renderInvoiceDiscountingCard(review[0], approval[0], attention[0]);
                pulse.invoiceDiscounting = {
                    awaiting: review[0] + approval[0],
                    needsAttention: attention[0]
                };
            })
            .fail(() => {
                events.markSectionUnavailable(['invoiceDiscountingCard']);
                pulse.invoiceDiscounting = null;
            });
    },

    renderInvoiceDiscountingCard: (review, approval, attention) => {
        const $card = $('#invoiceDiscountingCard');
        const total = review + approval;
        helper.countTo($card.find('.js-value'), total);
        $card.find('.js-value')
            .toggleClass('dash-num-attention', total > 0)
            .toggleClass('text-dark', total === 0);
        const $footnote = $card.find('.js-footnote').empty()
            .append('<span class="legend-indicator bg-warning"></span>').append(document.createTextNode(review + ' to review · '))
            .append('<span class="legend-indicator bg-info ms-1"></span>').append(document.createTextNode(approval + ' to approve' + (attention > 0 ? ' · ' : '')));
        // A failed disbursement is money that did not move, so it is named on the card even
        // though it is not part of "awaiting you".
        if (attention > 0) {
            $footnote.append('<span class="legend-indicator bg-danger ms-1"></span>')
                .append(document.createTextNode(attention + ' needing attention'));
        }
    },

    // ---------- client dual control ----------

    loadClientChanges: () => {
        if (!$('#clientChangesCard').length) return null;
        // One call for both numbers — the queue's own header endpoint already returns them together.
        return $.ajax({
            url: '/api/back-office/onboarding/requests/pending/count',
            success: (counts) => {
                if (isNullOrUndefined(counts) || typeof counts.failed !== 'number') {
                    events.markSectionUnavailable(['clientChangesCard']);
                    pulse.clientChanges = null;
                    return;
                }
                events.markSectionAvailable('clientChangesCard');
                events.renderClientChangesCard(counts.pending, counts.failed);
                pulse.clientChanges = { notApplied: counts.failed, awaiting: counts.pending };
            },
            error: () => {
                events.markSectionUnavailable(['clientChangesCard']);
                pulse.clientChanges = null;
            }
        });
    },

    renderClientChangesCard: (awaiting, notApplied) => {
        const $card = $('#clientChangesCard');
        helper.countTo($card.find('.js-value'), awaiting);
        $card.find('.js-value')
            .toggleClass('dash-num-attention', awaiting > 0)
            .toggleClass('text-dark', awaiting === 0);
        // A change that was approved and then failed to apply is named on the card even though it is
        // not part of "awaiting you" — it is a client record that was never actually changed, and
        // nobody is waiting on it, so this line is the only thing that will ever mention it here.
        const $footnote = $card.find('.js-footnote').empty();
        if (notApplied > 0) {
            // The window is named rather than implied. The count deliberately looks back only two
            // days (FAILED never clears itself, so an all-time tally would only ever climb), and a
            // bare number here would be read as "all of them".
            $footnote.append('<span class="legend-indicator bg-danger"></span>')
                .append(document.createTextNode(notApplied + ' approved but not applied · last 2 days'));
            return;
        }
        // Said plainly rather than left blank: "nothing failed recently" is information, and an empty
        // line reads as a number the card failed to load.
        $footnote.append(document.createTextNode('Nothing failed to apply recently'));
    },

    // ---------- batch payments ----------

    loadBatches: () => {
        if (!$('#batchCard').length) return null;
        return $.ajax({
            url: '/api/back-office/batch/paginated',
            data: { draw: 1, start: 0, length: 100 },
            success: (page) => {
                if (!page || !Array.isArray(page.data)) {
                    events.markSectionUnavailable(['batchCard']);
                    pulse.batches = null;
                    return;
                }
                events.markSectionAvailable('batchCard');
                const rows = page.data;
                events.renderBatchCard(rows);
                pulse.batches = {
                    failed: rows.filter(b => FAILED_STATES.includes(b.status)).length,
                    partial: rows.filter(b => !FAILED_STATES.includes(b.status) && b.failedEntries > 0).length
                };
            },
            error: () => {
                events.markSectionUnavailable(['batchCard']);
                pulse.batches = null;
            }
        });
    },

    renderBatchCard: (rows) => {
        const $stats = $('#batchCard .js-batch-stats').empty();
        const inFlight = rows.filter(b => !SUCCESS_STATES.includes(b.status)
            && !FAILED_STATES.includes(b.status) && !CLOSED_STATES.includes(b.status)).length;
        const complete = rows.filter(b => SUCCESS_STATES.includes(b.status)).length;
        const failed = rows.filter(b => FAILED_STATES.includes(b.status)).length;

        const stat = (value, label, tone) => '<div class="col">'
            + `<span class="d-block h2 mb-0 ${tone || ''}">${value}</span>`
            + `<span class="d-block text-muted small">${label}</span>`
            + '</div>';
        $stats.append(stat(inFlight, 'in flight'));
        $stats.append(stat(complete, 'complete', 'text-success'));
        $stats.append(stat(failed, 'failed', failed ? 'text-danger' : ''));

        const partial = rows.filter(b => b.failedEntries > 0).length;
        $('#batchCard .js-footnote').text(partial
            ? partial + ' batch(es) have failed entries · of the last ' + rows.length
            : 'Of the last ' + rows.length + ' batches');
    },

    // ---------- recent transactions ----------

    loadTransactions: () => {
        if (!$('#tranCard').length) return null;
        return $.ajax({
            url: '/api/back-office/transactions/paginated',
            data: { draw: 1, start: 0, length: 100 },
            success: (page) => {
                if (!page || !Array.isArray(page.data)) {
                    events.markSectionUnavailable(['tranCard']);
                    pulse.transactions = null;
                    return;
                }
                events.markSectionAvailable('tranCard');
                const rows = page.data;
                events.renderTransactionsCard(rows);
                pulse.transactions = {
                    failed: rows.filter(events.isFailedTransaction).length
                };
            },
            error: () => {
                events.markSectionUnavailable(['tranCard']);
                pulse.transactions = null;
            }
        });
    },

    // A transaction can reach COMPLETED with a failure code (the bank or the provider declined it): the
    // history badges that "TRAN FAILED" (helper.js getTranDisplayBadge), so the card must not count it
    // as completed. Batches carry no such code and keep the status-only test.
    isFailedTransaction: (t) => FAILED_STATES.includes(t.status)
        || (SUCCESS_STATES.includes(t.status) && t.responseCode !== '000'),

    renderTransactionsCard: (rows) => {
        const $card = $('#tranCard');
        const inFlight = rows.filter(t => !SUCCESS_STATES.includes(t.status)
            && !FAILED_STATES.includes(t.status) && !CLOSED_STATES.includes(t.status)).length;
        const failed = rows.filter(events.isFailedTransaction).length;
        const complete = rows.filter(t => SUCCESS_STATES.includes(t.status)).length
            - rows.filter(t => SUCCESS_STATES.includes(t.status) && events.isFailedTransaction(t)).length;

        helper.countTo($card.find('.js-value'), inFlight);
        const total = Math.max(1, rows.length);
        $card.find('.js-bar-success').css('width', (complete / total * 100) + '%');
        $card.find('.js-bar-failed').css('width', (failed / total * 100) + '%');
        $card.find('.js-footnote').empty()
            .append('<span class="legend-indicator bg-success"></span>').append(document.createTextNode(complete + ' completed · '))
            .append('<span class="legend-indicator bg-danger ms-1"></span>').append(document.createTextNode(failed + ' failed · of the last ' + rows.length));
    },

    // ---------- corporate clients ----------

    loadCorporates: () => {
        if (!$('#corporatesCard').length) return null;
        return $.ajax({
            url: '/api/back-office/client/CORPORATE/paginated',
            data: { draw: 1, start: 0, length: 1 },
            success: (page) => {
                if (!page || typeof page.recordsTotal !== 'number') {
                    events.markSectionUnavailable(['corporatesCard']);
                    return;
                }
                events.markSectionAvailable('corporatesCard');
                helper.countTo($('#corporatesCard .js-value'), page.recordsTotal);
                $('#corporatesCard .js-footnote').text('Corporate clients on the platform');
            },
            error: () => events.markSectionUnavailable(['corporatesCard'])
        });
    },

    // ---------- exchange rates ----------

    loadRates: () => {
        if (!$('#ratesCard').length) return null;
        return $.ajax({
            url: '/api/exchange-rates',
            success: (rates) => {
                if (!Array.isArray(rates)) {
                    events.markSectionUnavailable(['ratesCard']);
                    return;
                }
                events.markSectionAvailable('ratesCard');
                events.renderRatesCard(rates);
            },
            error: () => events.markSectionUnavailable(['ratesCard'])
        });
    },

    renderRatesCard: (rates) => {
        const $lines = $('#ratesCard .js-rates-lines').empty();
        if (!rates.length) {
            $lines.append('<span class="text-muted small">No exchange rates published yet today.</span>');
            return;
        }
        // The full list runs to a dozen currencies and would dwarf the cards next
        // to it — show the ones ops actually quote, push the rest to All rates.
        const PREFERRED = ['USD', 'ZWG', 'ZAR', 'GBP', 'EUR', 'BWP'];
        const totalCount = rates.length;
        rates = rates.slice().sort((a, b) => {
            const ia = PREFERRED.indexOf(a.currencyId), ib = PREFERRED.indexOf(b.currencyId);
            return (ia < 0 ? PREFERRED.length : ia) - (ib < 0 ? PREFERRED.length : ib);
        }).slice(0, 6);
        // Rendered as a table so each Buy/Mid/Sell heading sits directly above its column.
        const $table = $('<table class="dash-rates-table w-100">');
        $('<thead>').append($('<tr class="text-muted small">')
            .append($('<th>').text('Currency'))
            .append($('<th class="text-end">').text('Buy'))
            .append($('<th class="text-end">').text('Mid'))
            .append($('<th class="text-end">').text('Sell')))
            .appendTo($table);
        const $tbody = $('<tbody>').appendTo($table);
        rates.forEach((r, i) => {
            const $ccy = $('<span class="d-flex align-items-center">')
                .append($('<img class="avatar avatar-xss avatar-4x3 me-2">')
                    .attr('src', getFlagByCurrency(r.currencyId))
                    .attr('alt', r.currencyId + '-flag'))
                .append($('<span class="fw-semibold text-dark">').text(getDisplayText(r.currencyId)));
            $('<tr class="dash-row-in">').css('--dash-row', i)
                .append($('<td>').append($ccy))
                .append($('<td class="text-end dash-rate-num">').text(formatAmount(r.buyRate, null, 4)))
                .append($('<td class="text-end dash-rate-num fw-semibold text-dark">').text(formatAmount(r.midRate, null, 4)))
                .append($('<td class="text-end dash-rate-num">').text(formatAmount(r.sellRate, null, 4)))
                .appendTo($tbody);
        });
        $lines.append($table);
        const remaining = totalCount - rates.length;
        if (remaining > 0) {
            $lines.append($('<a class="d-block small mt-1" href="/exchange-rates">')
                .text('+' + remaining + ' more on the full rates page'));
        }
    },

    // ---------- pulse strip ----------

    renderPulse: () => {
        const $chips = $('#pulseChips').empty();
        const attention = [];

        if (pulse.rtgs && pulse.rtgs.awaitingReview > 0) {
            attention.push({
                label: pulse.rtgs.awaitingReview + ' RTGS awaiting review',
                href: '/back-office/transactions/rtgs', tone: 'warning'
            });
        }
        if (pulse.batches && pulse.batches.failed > 0) {
            attention.push({
                label: pulse.batches.failed + ' failed batch(es)',
                href: '/back-office/batch-payments', tone: 'danger'
            });
        }
        if (pulse.batches && pulse.batches.partial > 0) {
            attention.push({
                label: pulse.batches.partial + ' batch(es) with failed entries',
                href: '/back-office/batch-payments', tone: 'warning'
            });
        }
        if (pulse.transactions && pulse.transactions.failed > 0) {
            attention.push({
                label: pulse.transactions.failed + ' recent transaction error(s)',
                href: '/back-office/transactions', tone: 'danger'
            });
        }
        if (pulse.invoiceDiscounting && pulse.invoiceDiscounting.needsAttention > 0) {
            attention.push({
                label: pulse.invoiceDiscounting.needsAttention + ' invoice disbursement(s) needing attention',
                href: '/back-office/invoice-discounting', tone: 'danger'
            });
        }
        // Danger, not warning: each one is money whose whereabouts nobody has confirmed, and a wallet transfer
        // holds its batch open until settled.
        if (pulse.walletOutcomes && pulse.walletOutcomes.awaiting > 0) {
            attention.push({
                label: pulse.walletOutcomes.awaiting + ' payment(s) awaiting an outcome',
                href: '/back-office/transactions/wallet-outcomes', tone: 'danger'
            });
        }
        if (pulse.invoiceDiscounting && pulse.invoiceDiscounting.awaiting > 0) {
            attention.push({
                label: pulse.invoiceDiscounting.awaiting + ' invoice(s) awaiting you',
                href: '/back-office/invoice-discounting', tone: 'warning'
            });
        }
        // A change approved and then not applied is a client record the bank believes it changed and
        // did not, and NOBODY is waiting on it — so unless the strip says so, the dashboard reads
        // "All queues clear" while the record is still wrong. Danger tone and listed before the
        // queue, exactly like the invoice disbursement chip above it. The link carries the filter, so
        // it opens the failures themselves rather than the default waiting-for-you queue.
        // The window is named here too: this count looks back two days, and the chip beside it
        // counting the QUEUE does not, so a strip that said only "1 not applied" would read as
        // every failure there has ever been.
        if (pulse.clientChanges && pulse.clientChanges.notApplied > 0) {
            attention.push({
                // "Approved but" is the whole message: without it the strip cannot tell an approved
                // change that failed from one that was rejected, and only the former needs anyone.
                label: pulse.clientChanges.notApplied + (pulse.clientChanges.notApplied === 1
                        ? ' client change approved but not applied · last 2 days'
                        : ' client changes approved but not applied · last 2 days'),
                href: '/back-office/onboarding/approvals?status=FAILED', tone: 'danger'
            });
        }
        // The queue rides the strip too, listed like the RTGS and invoice queues so a checker's
        // outstanding work is on the strip they actually read.
        if (pulse.clientChanges && pulse.clientChanges.awaiting > 0) {
            attention.push({
                label: pulse.clientChanges.awaiting + (pulse.clientChanges.awaiting === 1
                        ? ' client change awaiting approval'
                        : ' client changes awaiting approval'),
                href: '/back-office/onboarding/approvals', tone: 'warning'
            });
        }
        if (pulse.telegraphicTransfer && pulse.telegraphicTransfer.awaiting > 0) {
            attention.push({
                label: pulse.telegraphicTransfer.awaiting + ' telegraphic transfer(s) awaiting you',
                href: '/back-office/transactions/telegraphic-transfer', tone: 'warning'
            });
        }

        // Roles whose gates render none of the monitored cards (e.g. a plain
        // BACK_OFFICE umbrella role) get a neutral greeting, not a false alarm.
        if (!$('#rtgsCard, #batchCard, #tranCard, #telegraphicTransferCard, #invoiceDiscountingCard, #clientChangesCard, #walletOutcomesGate').length) {
            $('#pulseDot').attr('data-tone', 'ok');
            helper.setVerdict('Ready when you are');
            $('#pulseSubline').text('Nothing here needs monitoring — jump in from the quick actions.');
            return;
        }

        const cardsAnswered = Object.values(pulse).some(v => v !== null);
        if (!cardsAnswered) {
            $('#pulseDot').attr('data-tone', 'warning');
            helper.setVerdict('No live data right now');
            $('#pulseSubline').text('None of the dashboard sources answered — upstream services may be down.');
            return;
        }

        if (!attention.length) {
            $('#pulseDot').attr('data-tone', 'ok');
            helper.setVerdict('All queues clear');
            $('#pulseSubline').text('Nothing needs your attention right now.');
            return;
        }

        const worst = attention.some(a => a.tone === 'danger') ? 'danger' : 'warning';
        $('#pulseDot').attr('data-tone', worst);
        helper.setVerdict(attention.length === 1
            ? 'One thing needs attention'
            : attention.length + ' things need attention');
        $('#pulseSubline').text('Jump straight to each one from the chips.');
        attention.forEach((a, i) => {
            $chips.append($(`<a class="dash-attention-chip is-${a.tone}">`)
                .attr('href', a.href)
                .css('animation-delay', (i * 90) + 'ms')
                .text(a.label));
        });
    },

    // ---------- shared ----------

    /**
     * Mark cards whose data source failed. Last-known numbers stay visible —
     * for an ops dashboard a stale queue depth beats a blank card — but the
     * card dims and carries a warning note until the next successful refresh.
     */
    markSectionUnavailable: (cardIds) => {
        cardIds.forEach(id => {
            const $card = $('#' + id);
            // First-load failure: stop the skeleton shimmer, show unknown.
            $card.find('.dash-skeleton').each(function () {
                $(this).removeAttr('class').text('—');
            });
            $card.addClass('dash-stale');
            if (!$card.find('.js-unavailable').length) {
                $card.find('.card-body').append('<span class="d-block js-unavailable dash-stale-note small mt-2">'
                    + '<i class="bi-wifi-off me-1"></i>Live data unavailable — numbers may be out of date.</span>');
            }
        });
    },

    /** Undo markSectionUnavailable once the card's source answers again. */
    markSectionAvailable: (cardId) => {
        $('#' + cardId).removeClass('dash-stale').find('.js-unavailable').remove();
    }
};

const helper = {
    /**
     * Set the verdict headline with a small entrance animation — but only when
     * the text actually changes, so the 60s auto-refresh doesn't twitch.
     */
    setVerdict: (text) => {
        const $h = $('#pulseHeadline');
        if ($h.text() === text) return;
        $h.removeClass('dash-verdict-swap');
        void $h[0].offsetWidth; // restart the CSS animation
        $h.text(text).addClass('dash-verdict-swap');
    },

    /**
     * Animate a headline number from its current value to the target. The
     * theme's HSCounter is scroll-appear-based and reads static markup, so it
     * cannot follow AJAX values that refresh every minute — this can.
     */
    countTo: ($el, target) => {
        const from = parseInt($el.text(), 10);
        const start = isNaN(from) ? 0 : from;
        if (start === target) {
            $el.text(target);
            return;
        }
        if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
            $el.text(target);
            return;
        }
        const duration = 600;
        const startedAt = performance.now();
        const step = (now) => {
            const progress = Math.min(1, (now - startedAt) / duration);
            const eased = 1 - Math.pow(1 - progress, 3);
            $el.text(Math.round(start + (target - start) * eased));
            if (progress < 1) requestAnimationFrame(step);
        };
        requestAnimationFrame(step);
    }
};

$(document).ready(function () {
    initializeCsrf();
    setup.bindUI();
    initializeTermsAcceptance(termsAccepted);
    setup.loadData();
    setup.autoRefresh();
});
