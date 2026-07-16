/**
 * Topbar profile switcher.
 *
 * Loaded on every client page (see fragments/scripts.html) but ONLY while multi-profile access is on.
 * The topbar renders the plain profile name server-side; this script upgrades it into a dropdown only
 * when the user genuinely has more than one profile, so a single-profile user sees exactly what they
 * have always seen.
 *
 * Everything here is namespaced (profileSwitcher / switchActiveProfile) because this file loads
 * alongside each page's own controller, which owns the generic `setup` / `events` / `helper` names.
 */

/**
 * Makes a profile the session's active one, then navigates. Shared by this switcher and the My Profiles
 * page: deep state (a transaction, a batch) belongs to the profile you were in, so every switch lands on
 * a page that is valid at the new profile rather than a stale id that now 404s.
 */
let profileSwitchInFlight = false;

function switchActiveProfile(participantId, participantName, destination, button) {
    // A switch rewrites the session; two in flight would race to decide which profile you end up in.
    // The dropdown rows are not form buttons and cannot be disabled the same way, so guard centrally.
    if (isNullOrUndefined(participantId) || profileSwitchInFlight) {
        return;
    }

    profileSwitchInFlight = true;

    if (!isNullOrUndefined(button)) {
        disableFormSubmit(true, button);
    }

    $.ajax({
        type: 'POST',
        url: '/api/client/profiles/switch',
        contentType: 'application/json; charset=utf-8',
        data: JSON.stringify({participantId: participantId}),
        success: function (response) {
            const name = isNullOrUndefined(response) || isNullOrUndefined(response.participantName)
                ? participantName
                : response.participantName;

            displayToaster('Profile switched', `Now viewing ${name}`, 'success');
            redirectToUrl(destination, 2000);
        },
        error: function (xhr) {
            // Released only here: on success we are leaving the page anyway, and restoring the control
            // first would flash an enabled button the user could double-click into a second switch.
            profileSwitchInFlight = false;

            if (!isNullOrUndefined(button)) {
                disableFormSubmit(false, button);
            }

            const message = getSafeErrorMessage(xhr, 'We could not switch profile, please try again later.');
            displayToaster('Switch failed', message, 'error');
        }
    });
}

const profileSwitcher = {
    container: null,
    activeParticipantId: null,

    bindUI: () => {
        profileSwitcher.container = $('#profileSwitcher');
        profileSwitcher.activeParticipantId = profileSwitcher.container.data('active-participant-id');
    },

    onClickEvents: () => {
        $(document).on('click', '.profile-switch-item', function () {
            const item = $(this);

            // The profile you are already in is listed (so you can see where you are) but is not a target.
            if (item.hasClass('disabled')) {
                return;
            }

            switchActiveProfile(item.data('participant-id'), item.data('participant-name'), '/', null);
        });
    },

    loadProfiles: () => {
        $.ajax({
            type: 'GET',
            url: '/api/client/profiles',
            success: function (response) {
                // One profile is the normal case: leave the topbar exactly as the server rendered it.
                if (!isArray(response) || response.length < 2) {
                    return;
                }

                profileSwitcher.render(response);
            },
            error: function (xhr) {
                // Say so rather than quietly dropping the switcher: to a multi-profile approver a missing
                // switcher looks like access was revoked, and they would raise a ticket for a blip.
                const message = getSafeErrorMessage(xhr, 'We could not load your profiles, please try again later.');
                displayToaster('Profiles unavailable', message, 'warning');
            }
        });
    },

    /** Builds one dropdown row per profile. Names are user data — escape before they touch .html(). */
    buildItems: (profiles) => {
        return profiles.map(function (profile) {
            const isActive = profile.participantId === profileSwitcher.activeParticipantId;
            const name = escapeHtml(profile.participantName);
            const homeBadge = profile.home
                ? '<span class="badge bg-soft-primary text-primary ms-2">Default</span>'
                : '';
            const activeTick = isActive
                ? '<i class="bi-check2 text-success ms-2"></i>'
                : '';

            return `<a class="dropdown-item profile-switch-item d-flex align-items-center${isActive ? ' disabled' : ''}"
                       href="javascript:;"
                       data-participant-id="${escapeHtml(profile.participantId)}"
                       data-participant-name="${name}">
                        <span class="text-truncate">${name}</span>
                        ${homeBadge}${activeTick}
                    </a>`;
        }).join('');
    },

    render: (profiles) => {
        const items = profileSwitcher.buildItems(profiles);
        const activeName = escapeHtml($('#profileSwitcherName').text().trim());

        profileSwitcher.container.html(
            `<div class="dropdown">
                 <a class="profile-switch-toggle dropdown-toggle d-inline-flex align-items-center"
                    href="javascript:;" id="profileSwitcherDropdown" data-bs-toggle="dropdown"
                    aria-expanded="false" aria-label="Switch profile">
                     <h5 class="card-title mb-0 me-1">${activeName}</h5>
                 </a>
                 <div class="dropdown-menu profile-switch-menu" aria-labelledby="profileSwitcherDropdown">
                     <span class="dropdown-header">Switch profile</span>
                     ${items}
                 </div>
             </div>`);

        // Phones never see the topbar block (d-none d-sm-inline-block), so the same rows also go into the
        // account menu, which is the one control that is on screen at 375px.
        $('#profileSwitcherMobileList').html(items);
        toggleElementVisibility('profileSwitcherMobile', true);
    }
};

$(document).ready(function () {
    profileSwitcher.bindUI();
    initializeCsrf();
    profileSwitcher.onClickEvents();
    profileSwitcher.loadProfiles();
});
