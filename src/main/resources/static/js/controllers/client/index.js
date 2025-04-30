const setup = {
    initializeUtils: () => {
        if (!termsAccepted) {
            $('#termsModal').modal('show');
        }
        helper.updateAdvertImage();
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
        let url = `/api/user/acceptTerms`;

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
        logout();
    }
}

const helper = {
    updateAdvertImage: () => {
        const images = [
            {src: "pension-loans.jpg", alt: "Pension Loans", styled: false},
            {src: "click-send-now-remit-v2.jpg", alt: "ClickSendNow", styled: false},
            {src: "salary-switch.png", alt: "Salary Switch", styled: true},
            {src: "ka-one-v2.jpg", alt: "Ka ONE", styled: false},
            {src: "swipe-card.png-v2.jpg", alt: "Swipe Card", styled: false},
            {src: "mobile-app.png", alt: "Mobile App", styled: false}
        ];

        const randomIndex = Math.floor(Math.random() * images.length);
        const selectedImage = images[randomIndex];
        const adBanner = document.getElementById("ad-banner");
        adBanner.src = `/img/ads/${selectedImage.src}`;
        adBanner.alt = selectedImage.alt;

        if (selectedImage.styled) {
            adBanner.classList.add('styled-ad-image');
        } else {
            adBanner.classList.remove('styled-ad-image');
        }
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.onClickEvents();
    setup.initializeUtils();
});
