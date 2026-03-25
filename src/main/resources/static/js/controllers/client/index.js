const setup = {
    initializeUtils: () => {
        if (!termsAccepted) {
            $('#termsModal').modal('show');
        }
        helper.updateAdvertImage();
        helper.showRandomNotice();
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
    showRandomNotice: () => {
        const notices = document.querySelectorAll('.notice-item');
        if (notices.length === 0) return;
        const randomIndex = Math.floor(Math.random() * notices.length);
        toggleElementVisibility(notices[randomIndex].id, true);
    },
    updateAdvertImage: () => {
        const images = [
            {src: "pension-loans.jpg", alt: "Pension Loans", styled: true},
            {src: "click-send-now-remit-v2.jpg", alt: "ClickSendNow", styled: true},
            {src: "salary-switch.png", alt: "Salary Switch", styled: true},
            {src: "ka-one-v2.jpg", alt: "Ka ONE", styled: true},
            {src: "swipe-card-v2.jpg", alt: "Swipe Card", styled: true},
            {src: "mobile-app.png", alt: "Mobile App", styled: true}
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
