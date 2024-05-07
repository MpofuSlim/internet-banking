const setup = {
    initializeStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        })
    }
}

$(document).ready(function () {
    setup.initializeStickyBlock();
});
