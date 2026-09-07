/**
 * "What is outstanding on this client" — the two compact badges in the client header's detail line,
 * beside "linked accounts" and "linked users".
 *
 * Dual control puts a client's record into two states the page's own fields cannot show. A captured
 * change is not applied until a second officer decides it, so the fields still read the old way; and
 * an approved change that then failed to apply leaves the record wrong with NOBODY waiting on it —
 * the maker captured, the checker signed, and neither is being asked for anything further. An officer
 * who cannot see either one is either about to capture the same change twice, or is reading a record
 * they believe is current and is not.
 *
 * Self-contained in one namespace, the same way client-feature-exceptions.js is: both detail pages
 * already declare page-scoped `setup` / `events` / `helpers`, so adding more globals would collide.
 * Operation names come from change-request-common.js so this line, the checker queue and the request
 * page cannot call the same change three different things.
 *
 * Reads the client id from the markup's data attribute, so it works on every client tab and not
 * only the ones that inline a `clientId`. No-ops when the markup is absent — which is also how the
 * authority gate reaches here: the fragment renders nothing for an officer who cannot open the
 * queue, so there is nothing to fill.
 */
const ClientChangeBanner = (function () {

    /**
     * Silent on failure, deliberately. This line decorates a header; it is never the reason the page
     * is useful, and a toast on every visit for a whole class of user would train them to dismiss
     * toasts. The queue itself remains the authoritative list either way.
     */
    function load(clientId) {
        $.ajax({
            type: 'GET',
            url: `/api/back-office/onboarding/requests/for-client/${encodeURIComponent(clientId)}`,
            success: function (requests) {
                if (isNullOrUndefined(requests) || !Array.isArray(requests)) {
                    return;
                }
                const pending = render('clientChangePendingItem', 'clientChangePendingText',
                    requests.filter(request => request.status === OPEN_STATUS),
                    count => count === 1 ? '1 change awaiting approval'
                        : `${count} changes awaiting approval`,
                    OPEN_STATUS);

                // The failures reaching this badge are WINDOWED to the same recent past the queue's
                // attention chip counts over, so the badge says so. Without the window in the words,
                // a header reading "1 change approved but not applied" claims to be the whole history of
                // this client and is not — and the day it goes quiet would look like the problem had
                // been fixed rather than aged out.
                const failed = render('clientChangeFailedItem', 'clientChangeFailedText',
                    requests.filter(request => request.status === FAILED_STATUS),
                    count => count === 1 ? '1 change approved but not applied · last 2 days'
                        : `${count} changes approved but not applied · last 2 days`,
                    FAILED_STATUS);

                // The list item carries the spacing, so it only exists when a badge is inside it —
                // an empty one leaves a gap in the header line for a client with nothing outstanding.
                toggleElementVisibility('clientChangeItems', pending || failed);
            }
        });
    }

    /**
     * One item per state. The label counts; the link goes where the officer can act — straight to the
     * request when there is exactly one, otherwise to the queue filtered to that state, because with
     * several there is no single "the" request to open.
     */
    function render(badgeId, textId, requests, label, status) {
        if (requests.length === 0) {
            // Hidden rather than rendered empty: a header that always says "0 changes awaiting" is a
            // line of chrome the officer learns to read past, including on the day it says otherwise.
            toggleElementVisibility(badgeId);
            return false;
        }

        $(`#${textId}`).text(label(requests.length));

        // Straight to the request when there is exactly one — that is the screen that can act on it.
        // With several there is no single "the" request, so the queue opens filtered to that status
        // AND narrowed to THIS client: otherwise the badge counts three and the list it opens shows
        // every client's pending work, leaving the officer to find the three it meant.
        $(`#${badgeId}`).attr('href', requests.length === 1
            ? `/back-office/onboarding/approvals/${encodeURIComponent(requests[0].id)}`
            : `/back-office/onboarding/approvals?status=${encodeURIComponent(status)}`
                + `&clientId=${encodeURIComponent(requests[0].clientId)}`);

        // The operation and, for a failure, the reason. Kept as a tooltip so the header line stays
        // one line: the officer sees WHAT without leaving, and the full detail is one click away.
        $(`#${badgeId}`).attr('title', requests.map(summarise).join('\n'));

        toggleElementVisibility(badgeId, true);
        return true;
    }

    /** Every value here was typed by a person or came back from the bank, so `.attr` escapes it. */
    function summarise(request) {
        let text = changeRequest.operationLabel(request.operation);
        if (changeRequest.hasText(request.displayName)) {
            text += ` — ${request.displayName}`;
        }
        if (changeRequest.hasText(request.failureMessage)) {
            text += `: ${request.failureMessage}`;
        }
        return text;
    }

    function init() {
        // The client id comes off the markup, not a page-scoped global: the header fragment renders
        // on every client tab and only some of those pages declare a `clientId`. Absent markup means
        // the authority gate did not render the item, so there is nothing to fill.
        const clientId = $('#clientChangeItems').data('client-id');
        if (!clientId) {
            return;
        }
        load(clientId);
    }

    return {init: init};
})();

$(document).ready(function () {
    ClientChangeBanner.init();
});
