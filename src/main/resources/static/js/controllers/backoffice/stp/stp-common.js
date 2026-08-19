/**
 * Shared STP badge rendering. The messages list and the message details page must never describe
 * the same message differently, so the pair lives here instead of as per-page twins. Load BEFORE
 * the page controller (both templates include this file first).
 */
const stpBadges = {
    humanize: (value) => isNullOrUndefined(value) ? '' : value.replaceAll('_', ' '),

    /**
     * Inbound money in, outbound money out — two colours so a mixed list reads at a glance.
     * Returns '' for a missing direction; the caller renders its own placeholder.
     */
    directionBadge: (direction, extraClass) => {
        if (isNullOrUndefined(direction)) {
            return '';
        }
        const tone = direction === 'INBOUND' ? 'info' : 'primary';
        return `<span class="badge bg-soft-${tone} text-${tone}${extraClass ? ' ' + extraClass : ''}">
                <span class="legend-indicator bg-${tone}"></span>${escapeHtml(stpBadges.humanize(direction))}</span>`;
    },

    /**
     * SUBMITTED is the normal outbound terminal in this release - the MT file has been handed to
     * TrustLink and nothing more is expected back - so it reads as delivery, not as limbo grey.
     * Tone is keyed off the STATUS ALONE: the suffixes below add detail, never a new colour.
     * gateClosed comes from the page (each screen reads the business-day status itself).
     * Returns '' for a missing status; the caller renders its own placeholder.
     */
    statusBadge: (status, direction, resubmitCount, gateClosed) => {
        if (isNullOrUndefined(status)) {
            return '';
        }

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

        let label = stpBadges.humanize(status);
        // On a non-business day an outbound PENDING is not "waiting for the next poller run" - it
        // is stopped until the calendar reopens. Saying so is the difference between an operator
        // chasing a stuck payment and one who knows exactly when it goes.
        if (gateClosed === true && direction === 'OUTBOUND' && status === 'PENDING') {
            label += ' (held)';
        }
        // A resubmitted message looks identical to a first send otherwise - and "has this already
        // been sent twice?" is the one question a double-payment check turns on.
        if (!isNullOrUndefined(resubmitCount) && resubmitCount > 0) {
            label += ` · resubmitted ×${resubmitCount}`;
        }

        return `<span class="badge bg-soft-${tone} text-${tone}">
                <span class="legend-indicator bg-${tone}"></span>${escapeHtml(label)}</span>`;
    }
};
