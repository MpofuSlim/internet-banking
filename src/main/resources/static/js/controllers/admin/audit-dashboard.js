const events = {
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
        $('#loginCount').text(stats.loginCount);
        $('#failedLoginCount').text(stats.failedLoginCount);
        $('#transactionCount').text(stats.transactionCount);
        $('#approvalCount').text(stats.approvalCount);

        const denied = stats.deniedCount || 0;
        $('#deniedFootnote').text(denied === 1
            ? '1 other action refused today'
            : `${denied} other actions refused today`);

        helpers.renderBars('#topActions', stats.topActions, 'No activity recorded today.');
        helpers.renderBars('#failedLoginsByUser', stats.failedLoginsByUser,
            'No failed sign-ins today. Nothing to look at here.');
        helpers.renderHours(stats.hourlyActivity);
    },
    // A row per label with a bar showing its share of the busiest one. No chart library: the app does
    // not use one anywhere else, and a bar is all this says.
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
    renderHours: (hours) => {
        const table = $('#hourlyActivity tbody');

        if (isNullOrUndefined(hours) || hours.length === 0) {
            table.html('<tr><td class="text-muted">No activity recorded today.</td></tr>');
            return;
        }

        // Every hour is shown, including the empty ones — dropping the quiet hours would misrepresent
        // the shape of the day.
        const highest = Math.max(...hours.map(hour => hour.count));

        const rows = hours.map(hour => {
            const share = highest > 0 ? Math.round((hour.count / highest) * 100) : 0;
            return `
                <tr>
                    <td class="text-muted small text-nowrap" style="width: 4rem">${escapeHtml(hour.label)}</td>
                    <td>
                        <div class="progress" style="height: .5rem">
                            <div class="progress-bar bg-primary" style="width: ${share}%"
                                 role="progressbar" aria-valuenow="${hour.count}" aria-valuemin="0"
                                 aria-valuemax="${highest}"></div>
                        </div>
                    </td>
                    <td class="text-end small text-nowrap" style="width: 4rem">${hour.count}</td>
                </tr>`;
        }).join('');

        table.html(rows);
    },
    renderUnavailable: () => {
        ['#loginCount', '#failedLoginCount', '#transactionCount', '#approvalCount']
            .forEach(selector => $(selector).text('—'));
        $('#deniedFootnote').text('');
        $('#topActions').html('<p class="text-muted mb-0">The numbers could not be loaded. Try again shortly.</p>');
        $('#failedLoginsByUser').html('<p class="text-muted mb-0">The numbers could not be loaded.</p>');
        $('#hourlyActivity tbody').html('<tr><td class="text-muted">The numbers could not be loaded.</td></tr>');
    }
}

$(document).ready(function () {
    initializeCsrf();
    events.loadStats();
});
