/*
 * The audit dashboard. Answers one question, in this order: is the trail actually recording, is
 * anything being turned away, and what has just happened?
 *
 * Modelled on the app's list/detail controllers (transaction-details.js): jQuery + helper.js, the
 * shared AuditDetails modal, no framework.
 */

// How often the page re-reads the numbers. The server caches them for two minutes, so this is cheap;
// it exists so a dashboard left open on a wall does not quietly go stale.
const REFRESH_MILLIS = 60000;

let hourlyChart = null;
let refreshTimer = null;

const events = {
    load: () => {
        events.loadHealth();
        events.loadStats();
    },
    /**
     * Read SEPARATELY from the counts, and never from the cache. The counts are a two-minute-old
     * picture, which is fine; "is the trail recording?" has to be true right now, or the Refresh button
     * is a lie and this screen keeps saying "Recording" for two minutes after it stopped.
     */
    loadHealth: () => {
        $.ajax({
            type: 'GET',
            url: '/api/admin/audit/health',
            success: function (response) {
                if (isNullOrUndefined(response)) {
                    helpers.renderHealthUnavailable();
                    return;
                }
                helpers.renderHealth(response);
            },
            error: function () {
                // No toast: loadStats raises one if the whole endpoint is down, and two toasts for one
                // outage is noise. The strip says it plainly instead.
                helpers.renderHealthUnavailable();
            }
        });
    },
    loadStats: () => {
        $.ajax({
            type: 'GET',
            url: '/api/admin/audit/stats',
            success: function (response) {
                if (isNullOrUndefined(response)) {
                    helpers.renderUnavailable();
                    return;
                }
                helpers.renderStats(response);
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong loading the audit dashboard');
                displayToaster('Request failed', message, 'error');
                helpers.renderUnavailable();
            }
        });
    }
}

const helpers = {
    renderStats: (stats) => {
        $('#failedLoginCount').text(stats.failedLoginCount);
        $('#deniedCount').text(stats.deniedCount);
        $('#transactionCount').text(stats.transactionCount);
        $('#approvalCount').text(stats.approvalCount);
        $('#totalEvents').text(stats.totalEvents);
        $('#loginCount').text(stats.loginCount);

        helpers.renderBars('#topActions', stats.topActions, 'Nothing has been recorded today yet.');
        helpers.renderBars('#failedLoginsByUser', stats.failedLoginsByUser,
            'No failed sign-ins today. Nothing to look at here.');

        // The feed FIRST, and the chart last inside its own guard: a throw from Chart.js used to take
        // the rest of this function with it and leave the feed stuck on its loading skeleton for ever.
        helpers.renderRecentEvents(stats.recentEvents);

        $('#lastUpdated').text(stats.generatedAt
            ? `Updated ${moment(stats.generatedAt).format("DD MMM YYYY HH:mm")}`
            : '');

        try {
            helpers.renderHourly(stats.hourlyActivity);
        } catch (e) {
            // A chart that cannot draw must not take the numbers down with it.
            console.error('The hourly activity chart could not be drawn', e);
            $('#peakHour').text('The chart could not be drawn.');
        }
    },

    /**
     * The state of the trail itself. The worst true thing wins — a trail that is switched off is not
     * made better by having plenty of partitions left. UNKNOWN is never treated as healthy.
     */
    health: (health) => {
        if (!health.recording) {
            return {
                tone: 'danger',
                headline: 'Not recording',
                detail: 'The audit switch is off, so nothing happening right now is being recorded. '
                    + 'Turn AUDIT_ENABLED back on under Admin → System Settings.'
            };
        }
        if (health.partitionRunwayMonths === 0) {
            return {
                tone: 'danger',
                headline: 'Recording is about to stop',
                detail: 'There is no storage partition for this month, so new records are being rejected. '
                    + 'A partition has to be created before anything else is recorded.'
            };
        }
        if (health.fallbackBacklogBytes > 0) {
            return {
                tone: 'warning',
                headline: 'Recording to disk',
                detail: `The database is refusing audit writes, so records are being held in a file `
                    + `(${helpers.fileSize(health.fallbackBacklogBytes)}). They will be replayed `
                    + `automatically once it recovers — the numbers below are short until then.`
            };
        }
        if (health.partitionRunwayMonths === 1) {
            return {
                tone: 'warning',
                headline: 'Recording — storage runs out next month',
                detail: 'Partitions exist for this month only. When they run out, records are rejected '
                    + 'and the trail stops. The monthly job normally extends them.'
            };
        }
        // UNKNOWN, and it does NOT get a green light. Either the table is not partitioned or the
        // catalog cannot be read — in both cases nobody can say how long recording has left, and a
        // reassuring tick over an unanswered question is exactly how a trail dies unnoticed.
        if (isNullOrUndefined(health.partitionRunwayMonths)) {
            return {
                tone: 'warning',
                headline: 'Recording — storage runway unknown',
                detail: 'Records are being written, but how much storage the trail has left could not be '
                    + 'read. Have someone confirm audit_logs is partitioned and that its partitions '
                    + 'reach beyond this month.'
            };
        }
        return {
            tone: 'success',
            headline: 'Recording',
            detail: health.lastEventAt
                ? `The trail is live — the last record landed ${moment(health.lastEventAt).fromNow()}.`
                : 'The trail is live. Nothing has been recorded yet today.'
        };
    },
    renderHealth: (health) => {
        const state = helpers.health(health);
        helpers.paintHealth(state.tone, state.headline, state.detail);

        $('#lastEventAt')
            .text(health.lastEventAt
                ? moment(health.lastEventAt).format("DD MMM YYYY HH:mm")
                : 'None yet');

        // Unknown is NOT the same as fine — say so rather than showing a reassuring number.
        const runway = health.partitionRunwayMonths;
        $('#partitionRunway').text(isNullOrUndefined(runway)
            ? 'Unknown'
            : (runway === 1 ? '1 month' : `${runway} months`));
    },
    paintHealth: (tone, headline, detail) => {
        $('#trailHealthCard')
            .removeClass('border-success border-warning border-danger')
            .addClass(`border-${tone}`);
        $('#trailHealthDot')
            .removeClass('audit-status-dot-success audit-status-dot-warning audit-status-dot-danger')
            .addClass(`audit-status-dot-${tone}`);

        $('#trailHealthHeadline').text(headline);
        $('#trailHealthDetail').text(detail);
    },
    /** The health check itself failed — say we do not know, never that everything is fine. */
    renderHealthUnavailable: () => {
        helpers.paintHealth('warning', 'The audit trail could not be checked',
            'This screen cannot tell whether records are being written right now. Try again shortly, '
            + 'and check the service if it keeps failing.');

        $('#lastEventAt').text('—');
        $('#partitionRunway').text('Unknown');
    },

    // A row per label with a bar showing its share of the busiest one.
    renderBars: (selector, rows, emptyMessage) => {
        const container = $(selector);

        if (isNullOrUndefined(rows) || rows.length === 0) {
            container.html(`<p class="text-muted mb-0">${escapeHtml(emptyMessage)}</p>`);
            return;
        }

        const highest = Math.max(...rows.map(row => row.count));

        const html = rows.map(row => {
            const share = highest > 0 ? Math.round((row.count / highest) * 100) : 0;
            const label = row.label ? row.label.replaceAll('_', ' ') : '—';
            return `
                <div class="mb-3">
                    <div class="d-flex justify-content-between align-items-center mb-1">
                        <span class="text-truncate me-2">${escapeHtml(label)}</span>
                        <span class="fw-semibold">${row.count}</span>
                    </div>
                    <div class="progress" style="height: .35rem">
                        <div class="progress-bar bg-primary" style="width: ${share}%"
                             role="progressbar" aria-valuenow="${row.count}" aria-valuemin="0"
                             aria-valuemax="${highest}"></div>
                    </div>
                </div>`;
        }).join('');

        container.html(html);
    },

    /** The 24 hours of today. Drawn as a chart, and repeated as a hidden table for screen readers. */
    renderHourly: (hours) => {
        if (isNullOrUndefined(hours) || hours.length === 0) {
            return;
        }

        const labels = hours.map(hour => hour.label);
        const counts = hours.map(hour => hour.count);

        $('#hourlyActivityTable tbody').html(hours.map(hour =>
            `<tr><td>${escapeHtml(hour.label)}</td><td>${hour.count}</td></tr>`).join(''));

        const busiest = Math.max(...counts);
        $('#peakHour').text(busiest > 0
            ? `Busiest at ${labels[counts.indexOf(busiest)]} — ${busiest} ${busiest === 1 ? 'record' : 'records'}`
            : 'Nothing recorded today yet');

        helpers.drawHourlyChart(labels, counts);
    },
    /**
     * BARS, not a line. An hour is a bucket, not a point on a continuous curve: a line drawn through
     * 00:00=7 and 09:00=6 slopes gracefully across the empty small hours and invites the reader to see
     * activity in the night that never happened. Bars say what is true — seven records in that hour,
     * nothing in the next.
     *
     * Chart.js straight, not the theme's HSChartJS wrapper: the wrapper's presets are still Chart.js 2
     * syntax (scales as arrays) and silently do nothing on the version vendored here. Re-themed on the
     * theme's own appearance event so the chart follows a dark/light switch.
     */
    drawHourlyChart: (labels, counts) => {
        const canvas = document.getElementById('hourlyActivityChart');
        if (!canvas) {
            return;
        }

        if (hourlyChart) {
            hourlyChart.data.labels = labels;
            hourlyChart.data.datasets[0].data = counts;
            hourlyChart.update();
            return;
        }

        const palette = helpers.chartPalette();

        hourlyChart = new Chart(canvas, {
            type: 'bar',
            data: {
                labels: labels,
                datasets: [{
                    label: 'Records',
                    data: counts,
                    backgroundColor: palette.line,
                    hoverBackgroundColor: palette.line,
                    borderRadius: 3,
                    borderSkipped: false,
                    // A quiet hour still gets a sliver, so the reader can see it was measured and found
                    // empty rather than not measured at all.
                    minBarLength: 2,
                    maxBarThickness: 18
                }]
            },
            options: {
                responsive: true,
                maintainAspectRatio: false,
                interaction: {mode: 'index', intersect: false},
                plugins: {
                    legend: {display: false},
                    tooltip: {
                        callbacks: {
                            label: (context) => {
                                const value = context.parsed.y;
                                return ` ${value} ${value === 1 ? 'record' : 'records'}`;
                            }
                        }
                    }
                },
                onResize: (chart) => {
                    chart.options.scales.x.ticks.maxTicksLimit = helpers.hourTickLimit();
                },
                scales: {
                    x: {
                        grid: {display: false},
                        ticks: {
                            color: palette.tick,
                            maxRotation: 0,
                            autoSkip: true,
                            maxTicksLimit: helpers.hourTickLimit()
                        }
                    },
                    y: {
                        beginAtZero: true,
                        grid: {color: palette.grid},
                        border: {display: false},
                        // Records are whole things — a y-axis offering "2.5 records" is nonsense.
                        ticks: {color: palette.tick, precision: 0}
                    }
                }
            }
        });
    },
    /**
     * How many hour labels the x-axis may show. Twelve fit across a desktop card; on a phone the same
     * twelve collide into an unreadable smear, so it drops to five. Re-read on every resize (onResize),
     * so rotating the phone fixes itself.
     */
    hourTickLimit: () => window.innerWidth < 576 ? 5 : 12,
    chartPalette: () => {
        // The app signals dark mode by putting .theme-dark on <html> (it swaps the whole stylesheet) —
        // NOT with the data-hs-appearance attribute the Front demos use. Read the wrong one and the
        // chart quietly draws light-theme gridlines onto a dark card.
        const dark = document.documentElement.classList.contains('theme-dark');
        const primary = getComputedStyle(document.documentElement)
            .getPropertyValue('--bs-primary').trim() || '#377dff';

        return {
            line: primary,
            // The theme's own chart colours (js/hs.theme-appearance-charts.js) — same greys the rest of
            // the app's dark mode uses.
            grid: dark ? '#2f3235' : '#e7eaf3',
            tick: dark ? '#c5c8cc' : '#97a4af'
        };
    },
    /**
     * Follows a light/dark switch. Deferred a frame: the theme swaps the stylesheet and the .theme-dark
     * class in its own listener, and reading the palette before that lands re-applies the OLD colours.
     */
    retheme: () => {
        if (!hourlyChart) {
            return;
        }

        requestAnimationFrame(function () {
            const palette = helpers.chartPalette();

            hourlyChart.data.datasets[0].backgroundColor = palette.line;
            hourlyChart.data.datasets[0].hoverBackgroundColor = palette.line;
            hourlyChart.options.scales.x.ticks.color = palette.tick;
            hourlyChart.options.scales.y.ticks.color = palette.tick;
            hourlyChart.options.scales.y.grid.color = palette.grid;
            hourlyChart.update();
        });
    },

    /** The newest records. Each one opens the same modal the search table opens. */
    renderRecentEvents: (records) => {
        const container = $('#recentEvents');

        if (isNullOrUndefined(records) || records.length === 0) {
            container.html(`
                <div class="list-group-item text-center py-5">
                    <span class="icon icon-sm icon-soft-secondary icon-circle mb-3">
                        <i class="bi-clock-history"></i>
                    </span>
                    <p class="text-muted small mb-0">
                        Nothing recorded today yet. Records appear here as people sign in and move money.
                    </p>
                </div>`);
            return;
        }

        // The timestamp sits UNDER the action, on the wide side of the row, so it can carry the app's
        // one date format in full ("12 Jul 2026 09:31") instead of a bare time that is ambiguous the
        // moment somebody reads it after midnight.
        const html = records.map(record => {
            const action = record.action ? record.action.replaceAll('_', ' ') : '—';
            const who = record.userFullName || record.username || 'Unknown user';
            const when = record.created ? moment(record.created).format("DD MMM YYYY HH:mm") : '—';

            return `
                <button type="button" class="list-group-item list-group-item-action viewAuditDetails"
                        data-item-id="${escapeHtml(record.id)}">
                    <div class="d-flex justify-content-between align-items-start">
                        <div class="me-2 text-truncate">
                            <span class="d-block fw-semibold text-truncate">${escapeHtml(action)}</span>
                            <span class="d-block text-muted small text-truncate">${escapeHtml(who)}</span>
                            <span class="d-block text-muted small text-nowrap">${escapeHtml(when)}</span>
                        </div>
                        <div class="text-end flex-shrink-0">
                            ${AuditDetails.resultBadge(record.result)}
                        </div>
                    </div>
                </button>`;
        }).join('');

        container.html(html);
    },

    fileSize: (bytes) => {
        if (bytes < 1024) {
            return `${bytes} bytes`;
        }
        if (bytes < 1024 * 1024) {
            return `${Math.round(bytes / 1024)} KB`;
        }
        return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
    },

    renderUnavailable: () => {
        ['#failedLoginCount', '#deniedCount', '#transactionCount', '#approvalCount', '#totalEvents',
            '#loginCount'].forEach(selector => $(selector).text('—'));

        $('#topActions').html('<p class="text-muted mb-0">The numbers could not be loaded. Try again shortly.</p>');
        $('#failedLoginsByUser').html('<p class="text-muted mb-0">The numbers could not be loaded.</p>');
        $('#recentEvents').html('<div class="list-group-item text-muted">The records could not be loaded.</div>');
        $('#lastUpdated').text('');

        // TEAR THE CHART DOWN. Left standing, it keeps drawing the last successful hours next to a row
        // of dashes — stale bars that a reader takes for today's activity for the rest of the day.
        if (hourlyChart) {
            hourlyChart.destroy();
            hourlyChart = null;
        }
        $('#hourlyActivityTable tbody').empty();
        $('#peakHour').text('The activity for today could not be loaded.');
    }
}

const setup = {
    onClickEvents: () => {
        $(document).on('click', '.viewAuditDetails', function () {
            AuditDetails.open($(this).attr('data-item-id'));
        });

        $('#refreshBtn').on('click', function () {
            events.load();
        });
    },
    autoRefresh: () => {
        refreshTimer = setInterval(events.load, REFRESH_MILLIS);
    },
    onThemeChange: () => {
        window.addEventListener('on-hs-appearance-change', helpers.retheme);
    }
}

$(document).ready(function () {
    initializeCsrf();
    events.load();
    setup.onClickEvents();
    setup.onThemeChange();
    setup.autoRefresh();
});
