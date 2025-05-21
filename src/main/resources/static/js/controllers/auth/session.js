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

        ['click', 'keydown', 'scroll'].forEach(evt =>
            document.addEventListener(evt, () => {
                authEvents.resetSessionTimers();
                authEvents.keepSessionAlive();
            })
        );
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
            },
            error: function() {
                authEvents.autoLogout();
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
        clearInterval(countdownInterval); // Stop existing countdown

        warningTimer = setTimeout(authEvents.showTimeoutModal, sessionTimeout - warningBefore);
        logoutTimer = setTimeout(authEvents.autoLogout, sessionTimeout);
        sessionTimeoutModal.modal('hide');
    }
}

$(document).ready(function () {
    authSetup.bindUI();
    authSetup.events();
    initializeCsrf();
    authEvents.resetSessionTimers();
});
