/**
 * My Profiles.
 *
 * The cards are rendered entirely server-side — the profile, the mandate held there, the account count and
 * the approval queue are all cheap database reads, so there is nothing to fetch and nothing to wait for.
 * This file only wires the two actions.
 *
 * Switching is done by switchActiveProfile() in profile-switcher.js, which is already on the page (the same
 * feature flag gates both), so there is exactly one implementation of "become this profile".
 */

const setup = {
    onClickEvents: () => {
        $(document).on('click', '.switch-profile-btn', function () {
            const button = $(this);
            switchActiveProfile(button.data('participant-id'), button.data('participant-name'), '/', button);
        });

        // Switch-and-jump — the whole point of the page is to land an approver on the work.
        $(document).on('click', '.review-approvals-btn', function () {
            const button = $(this);
            const participantId = button.data('participant-id');

            // Transactions is the only consolidated list a client has: everything awaiting a decision is
            // reachable from there. Already on this profile? Then there is nothing to switch — just go.
            if (participantId === activeProfileId) {
                window.location.href = '/transactions';
                return;
            }

            switchActiveProfile(participantId, button.data('participant-name'), '/transactions', button);
        });
    }
};

$(document).ready(function () {
    initializeCsrf();
    setup.onClickEvents();
});
