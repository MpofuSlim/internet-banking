const setup = {
    initializeUtils: () => {
        helper.updateAdvertImage();
        helper.showRandomNotice();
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
    initializeTermsAcceptance(termsAccepted);
    setup.initializeUtils();
});
