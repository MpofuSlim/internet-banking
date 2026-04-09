/**
 * Back Office — ZIMRA Customs Assessment inquiry (standalone, HSStepForm 2-step).
 * Step 1: Enter assessment number. Step 2: Show assessment details.
 */

let assessmentInput, inquiryBtn, lookupAnotherBtn;
let stepFormInstance;

const setup = {
    bindUI: () => {
        assessmentInput = $('#assessmentInput');
        inquiryBtn = $('#inquiryBtn');
        lookupAnotherBtn = $('#lookupAnotherBtn');
    },

    initializeComponents: () => {
        stepFormInstance = new HSStepForm('.js-step-form', {
            onNextStep: function () {},
            onPrevStep: function () {}
        });
    },

    attachListeners: () => {
        inquiryBtn.on('click', function () {
            events.inquireAssessment();
        });

        lookupAnotherBtn.on('click', function () {
            events.resetForm();
        });
    }
};

const events = {
    inquireAssessment: () => {
        clearValidationErrors();

        var assessmentNumber = assessmentInput.val().trim();

        if (!helpers.validateForm(assessmentNumber)) {
            return;
        }

        disableFormSubmit(true, inquiryBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/utility/inquiry',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                provider: 'ZIMRA',
                providerProduct: 'CUSTOMS_DUTY',
                destinationAccount: assessmentNumber
            }),
            success: function (response) {
                if (response.responseCode === '000') {
                    var data = response.additionalData || {};

                    $('#resultAssessment').text(assessmentNumber);
                    $('#resultTaxpayerName').text(data.BILL_DETAILS || 'N/A');
                    $('#resultAmount').text(data.BILL_AMOUNT || 'N/A');
                    $('#resultCurrency').text(data.CURRENCY_CODE || '');
                    $('#resultBillAccount').text(data.BILL_ACCOUNT || 'N/A');
                    $('#resultConfirmation').text(data.CONFIRMATION_PROMPT || '');

                    toggleElementVisibility('resultSuccessCard', true);
                    toggleElementVisibility('resultErrorCard');
                } else {
                    var message = response.responseDescription || 'Assessment inquiry failed';
                    $('#errorDescription').text(message);

                    toggleElementVisibility('resultSuccessCard');
                    toggleElementVisibility('resultErrorCard', true);
                }

                helpers.goToStep('customsResultStep');
            },
            error: function (xhr) {
                var message = getSafeErrorMessage(xhr, 'Failed to look up assessment');
                displayToaster('Error', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, inquiryBtn);
            }
        });
    },

    resetForm: () => {
        assessmentInput.val('');
        clearValidationErrors();
        helpers.goToStep('customsInputStep');
        assessmentInput.focus();
    }
};

const helpers = {
    validateForm: (assessmentNumber) => {
        var isValid = true;

        if (!assessmentNumber) {
            showFieldError('assessmentInput', 'Please enter an assessment number');
            isValid = false;
        }

        return isValid;
    },

    goToStep: (targetStepId) => {
        $('#customsStepFormContent > div').hide();
        $('#' + targetStepId).show();

        var steps = $('#customsStepFormProgress .step-item');
        var targetIndex = targetStepId === 'customsInputStep' ? 0 : 1;

        steps.each(function (index) {
            if (index <= targetIndex) {
                $(this).addClass('active');
            } else {
                $(this).removeClass('active');
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeComponents();
    setup.attachListeners();
});
