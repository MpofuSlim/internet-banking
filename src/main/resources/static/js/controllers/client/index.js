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
        logout();
    }
}

const helper = {
    updateAdvertImage: () => {
        const images = [
            {src: "loans.png", alt: "Loans", styled: true},
            {src: "mobile-app.png", alt: "Mobile App", styled: false},
            {src: "click-send-now-remit.png", alt: "ClickSendNow", styled: true},
            {src: "salary-switch.png", alt: "Salary Switch", styled: false},
            {src: "mega-merchants.png", alt: "Mega Merchants", styled: true},
            {src: "ka-one.png", alt: "Ka ONE", styled: false},
            {src: "swipe-card.png", alt: "Swipe Card", styled: true},
            {src: "scratch-and-win.png", alt: "Scratch and Win", styled: true}
        ];

        const currentHour = new Date().getHours();
        const userSeed = hashUUIDToSeed(adSeedId);

        // Get the current day of the year
        const currentDate = new Date();
        const startOfYear = new Date(currentDate.getFullYear(), 0, 0);
        const diff = currentDate - startOfYear;
        const oneDay = 1000 * 60 * 60 * 24;
        const dayOfYear = Math.floor(diff / oneDay);

        // Generate the seed based on the userSeed, current hour, and day of the year
        const adSeed = (dayOfYear * 1000 + currentHour * 100 + userSeed) % images.length;

        // Choose the image based on the generated seed
        const selectedImage = images[adSeed];

        // Set the image source and alt text dynamically
        const adBanner = document.getElementById("ad-banner");
        adBanner.src = `/img/ads/${selectedImage.src}`;
        adBanner.alt = selectedImage.alt;

        if (selectedImage.styled) {
            adBanner.classList.add('styled-ad-image');
        }
    }
}

$(document).ready(function () {
    initializeCsrf();
    setup.onClickEvents();
    setup.initializeUtils();
});
