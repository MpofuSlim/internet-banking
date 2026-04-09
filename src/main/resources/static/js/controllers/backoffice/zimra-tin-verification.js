/**
 * Back Office — ZIMRA TIN Verification (standalone, HSStepForm 2-step).
 * Step 1: Enter TIN (validated by HSBsValidation).
 * Step 2: Processing spinner → verification result.
 * Uses standard HSStepForm flow matching RTGS transfer pattern.
 */

let tinInput, verifyTinBtn;

const setup = {
    bindUI: () => {
        tinInput = $('#tinInput');
        verifyTinBtn = $('#verifyTinBtn');
    },

    initializeComponents: () => {
        HSBsDropdown.init();

        new HSStepForm('.js-step-form', {
            validator: HSBsValidation.init('.js-validate'),
            onNextStep: function () {
                events.verifyTin();
            },
            onPrevStep: function () {
                // Reset step 2 to processing state for next verification
                toggleElementVisibility('processingDiv', true);
                toggleElementVisibility('resultSuccessCard');
                toggleElementVisibility('resultErrorCard');
                toggleElementVisibility('resultFooter');
            }
        });
    }
};

const events = {
    verifyTin: () => {
        var tin = tinInput.val().trim();

        // Show processing, hide any stale results
        toggleElementVisibility('processingDiv', true);
        toggleElementVisibility('resultSuccessCard');
        toggleElementVisibility('resultErrorCard');
        toggleElementVisibility('resultFooter');

        $.ajax({
            type: 'POST',
            url: '/api/back-office/utility/inquiry',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({
                provider: 'ZIMRA',
                destinationAccount: tin
            }),
            success: function (response) {
                var now = moment().format("DD MMM YYYY HH:mm");
                var reference = response.reference || response.upstreamReference || '';

                // Hide processing spinner
                toggleElementVisibility('processingDiv');

                if (response.responseCode === '000') {
                    var data = response.additionalData || {};

                    $('#resultTin').text(tin);
                    $('#resultTaxpayerName').text(data.BILL_DETAILS || 'N/A');
                    $('#resultConfirmation').text(data.CONFIRMATION_PROMPT || '');
                    $('#resultResponseDescription').text(response.responseDescription || 'Taxpayer verified successfully');
                    $('#resultTimestamp').text(now);

                    if (reference) {
                        $('#resultReference').text(reference);
                        toggleElementVisibility('resultReferenceRow', true);
                    } else {
                        toggleElementVisibility('resultReferenceRow');
                    }

                    toggleElementVisibility('resultSuccessCard', true);
                } else {
                    var message = response.responseDescription || 'TIN verification failed';

                    $('#errorTin').text(tin);
                    $('#errorDescription').text(message);
                    $('#errorTimestamp').text(now);

                    if (reference) {
                        $('#errorReference').text(reference);
                        toggleElementVisibility('errorReferenceRow', true);
                    } else {
                        toggleElementVisibility('errorReferenceRow');
                    }

                    toggleElementVisibility('resultErrorCard', true);
                }

                toggleElementVisibility('resultFooter', true);
            },
            error: function (xhr) {
                toggleElementVisibility('processingDiv');
                var message = getSafeErrorMessage(xhr, 'Failed to verify TIN');
                displayToaster('Error', message, 'error');
                toggleElementVisibility('resultFooter', true);
            }
        });
    }
};

$(document).ready(function () {
    setup.bindUI();
    initializeCsrf();
    setup.initializeComponents();
});
