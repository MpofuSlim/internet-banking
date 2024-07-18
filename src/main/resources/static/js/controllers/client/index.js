const setup = {
    initializeUtils: () => {
        if (!termsAccepted) {
            $('#termsModal').modal('show');
        }
    },
    onClickEvents: () => {
        $('#acceptTermsBtn').click(function () {
            events.acceptTerms();
        });

        $('#declineTermsBtn').click(function () {
            events.declineTerms()
        });
    }
}

const events = {
    acceptTerms: () => {
        let url = `/api/client/user/acceptTerms`;

        $.ajax({
            type: "POST",
            url: url,
            success: function (response) {
                displayToaster('Request processed', "You have successfully accepted terms and conditions", 'success');
                $('#termsModal').modal('hide');
            },
            error: function () {
                displayToaster('Request failed', "We have failed to process request", 'error');
            }
        });
    },
    declineTerms: () => {
        window.location.href = '/auth/logout';
    }
}

$(document).ready(function () {
    setup.onClickEvents();
    setup.initializeUtils();
});
