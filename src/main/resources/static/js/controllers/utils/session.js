let userActivityTimeout;
const inactivityDuration = 10 * 60 * 1000; // 5 minutes in milliseconds

function startUserActivityTimeout() {
    userActivityTimeout = setTimeout(logoutUser, inactivityDuration);
}

function resetUserActivityTimeout() {
    clearTimeout(userActivityTimeout);
    startUserActivityTimeout();
}

function logoutUser() {
     // window.location.href = '/auth/logout';
}

$(document).on('mousemove keydown mousedown mouseup click dblclick input change scroll', resetUserActivityTimeout);

$(document).ajaxSend(function () {
    resetUserActivityTimeout();
});

document.addEventListener('DOMContentLoaded', function () {
    startUserActivityTimeout();
});
