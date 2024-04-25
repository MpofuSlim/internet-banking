let sourceAccountInput, destinationAccountInput, tranAmountInput, tranNarrationInput;
let sourceAccountCurrency;
let sourceAccountSpan, destinationAccountSpan, narrationSpan, currencySpan, amountSpan;

const setup = {
    bindUI: () => {
        sourceAccountInput = $('#tranSourceAccount');
        destinationAccountInput = $('#tranDestinationAccount');
        tranAmountInput = $('#tranAmount');
        tranNarrationInput = $('#tranNarration');
        sourceAccountSpan = $('#sourceAccountSpan');
        destinationAccountSpan = $('#destinationAccountSpan');
        narrationSpan = $('#narrationSpan');
        currencySpan = $('#currencySpan');
        amountSpan = $('#amountSpan');
    },
    initializeStepForm: () => {
        HSBsDropdown.init()
        new HSStepForm('.js-step-form', {
            finish: () => {
                document.getElementById("transferStepFormProgress").style.display = 'none'
                document.getElementById("transferStepFormContent").style.display = 'none'
                document.getElementById("transferStepSuccessMessage").style.display = 'block'
            },
            onNextStep: function () {
                helper.populateSummary();
                helper.scrollToTop();
            },
            onPrevStep: function () {
                helper.scrollToTop();
            }
        })
    }
}

const events = {}

const helper = {
    populateSummary: () => {

        const selectedAccount = helper.getSelectedAccount(sourceAccountInput.val());

        switch (transferType) {
            case 'Internal':
                sourceAccountSpan.text(selectedAccount.mask);
                destinationAccountSpan.text(destinationAccountInput.val());
                narrationSpan.text(tranNarrationInput.val());
                currencySpan.text(selectedAccount.currency);
                amountSpan.text(formatAmount(tranAmountInput.val()));
        }
    },
    scrollToTop: (el = '.js-step-form') => {
        el = document.querySelector(el)
        window.scrollTo({
            top: (el.getBoundingClientRect().top + window.scrollY) - 30,
            left: 0,
            behavior: 'smooth'
        })
    },
    getSelectedAccount(accountId) {
        return accounts.find(function (item) {
            return item.id === accountId;
        });
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.initializeStepForm();
});
