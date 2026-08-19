const warningBefore = 60000; // 1 minute

let warningTimer, logoutTimer, countdownInterval, sessionTimeoutModal, countdownTimerSpan;
let countdownSeconds = warningBefore / 1000; // 60 seconds

const authSetup = {
    bindUI: () => {
        sessionTimeoutModal = $('#sessionTimeoutModal');
        countdownTimerSpan = $('#countdownTimerSpan');
    },
    events: () => {
        window.addEventListener("storage", function(event) {
            if (event.key === "session-keep-alive") {
                authEvents.resetSessionTimers();
            }
            if (event.key === "session-expired") {
                authEvents.autoLogout();
            }
        });

        sessionTimeoutModal.on('hidden.bs.modal', function (e) {
            authHelpers.throttledKeepSessionAlive();
        });

        ['click', 'keydown', 'scroll'].forEach(evt =>
            document.addEventListener(evt, () => {
                authHelpers.throttledKeepSessionAlive();
            })
        );

        document.addEventListener("visibilitychange", () => {
            if (!document.hidden) {
                authHelpers.throttledKeepSessionAlive();
            }
        });
    }

}

const authEvents = {
    showTimeoutModal: () => {
        countdownSeconds = warningBefore / 1000;
        countdownTimerSpan.text(countdownSeconds);
        sessionTimeoutModal.modal('show');

        // Start countdown
        countdownInterval = setInterval(() => {
            countdownSeconds--;
            countdownTimerSpan.text(countdownSeconds);
            if (countdownSeconds <= 0) {
                clearInterval(countdownInterval);
            }
        }, 1000);
    },
    keepSessionAlive: () => {
        $.ajax({
            url: '/api/session/keep-alive',
            method: 'POST',
            success: function() {
                localStorage.setItem("session-keep-alive", Date.now());
                authEvents.resetSessionTimers();
            },
            error: function(xhr) {
                // 401 = Unauthorized (session expired or not authenticated)
                // 403 = Forbidden (CSRF failure or access denied)
                if (xhr.status === 401 || xhr.status === 403 || xhr.status === 0) {
                    console.warn('Session keep-alive failed with ' + xhr.status + ' - redirecting to login');
                    if (xhr.status === 401) {
                        // The body names the reason-specific login banner — never guess it here
                        window.location.href = loginRedirectUrl(xhr);
                    } else if (xhr.status === 403) {
                        // Keep-alive is permitted to every signed-in user, so a 403 here is a CSRF
                        // token from a dead session — "please sign in" is the honest banner
                        window.location.href = '/auth/login?error=unauth';
                    } else {
                        window.location.href = '/auth/login';
                    }
                } else {
                    // Other errors - still logout for safety
                    authEvents.autoLogout();
                }
            }
        });
    },
    autoLogout: () => {
        localStorage.setItem("session-expired", Date.now());
        logout();
    },
    resetSessionTimers: () => {
        clearTimeout(warningTimer);
        clearTimeout(logoutTimer);

        if (countdownInterval) {
            clearInterval(countdownInterval);
            countdownInterval = null;
        }

        warningTimer = setTimeout(authEvents.showTimeoutModal, sessionTimeout - warningBefore);
        logoutTimer = setTimeout(authEvents.autoLogout, sessionTimeout);
        sessionTimeoutModal.modal('hide');
    }
}

const authHelpers = {
    throttledKeepSessionAlive: throttle(authEvents.keepSessionAlive, 30000)
}

$(document).ready(function () {
    initializeCsrf(); // Setup CSRF tokens for all AJAX requests
    authSetup.bindUI();
    authSetup.events();
    authHelpers.throttledKeepSessionAlive();
});
