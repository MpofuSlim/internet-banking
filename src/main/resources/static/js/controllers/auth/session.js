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
                // 401 = Unauthorized (session expired), 403 could be CSRF or access denied
                if (xhr.status === 401 || xhr.status === 0) {
                    authEvents.autoLogout();
                } else if (xhr.status === 403) {
                    // CSRF token may have expired - reload page to get fresh token
                    console.warn('Session keep-alive failed with 403 - reloading page');
                    location.reload();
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
