let tranAuthorizationModal, verificationCodeSpan, approveTranForm;
let authSpinnerText, actionIdHiddenInput, tokenReferenceHiddenInput;
let twoStepCodeInput1, twoStepCodeInput2, twoStepCodeInput3, twoStepCodeInput4, twoStepCodeInput5, twoStepCodeInput6;

const setup = {
    bindUI: () => {
        tranAuthorizationModal = $('#tranAuthorizationModal');
        verificationCodeSpan = $('#verificationCodeSpan');
        actionIdHiddenInput = $('#actionIdHiddenInput');
        tokenReferenceHiddenInput = $('#tokenReferenceHiddenInput');
        authSpinnerText = $('#authSpinnerText');
        approveTranForm = $('#approveTranForm');
        twoStepCodeInput1 = $('#twoStepCodeInput1');
        twoStepCodeInput2 = $('#twoStepCodeInput2');
        twoStepCodeInput3 = $('#twoStepCodeInput3');
        twoStepCodeInput4 = $('#twoStepCodeInput4');
        twoStepCodeInput5 = $('#twoStepCodeInput5');
        twoStepCodeInput6 = $('#twoStepCodeInput6');
    },
    initializeStickyBlock: () => {
        new HSStickyBlock('.js-sticky-block', {
            targetSelector: document.getElementById('header').classList.contains('navbar-fixed') ? '#header' : null
        })
    },
    onClickEvents: () => {
        $(document).on('click', '.cancelTranBtn', function () {
            events.cancelTransaction();
        });

        $(document).on('click', '.downloadTranConfirmationBtn', function () {
            events.downloadTranConfirmation();
        });

        $(document).on('click', '.initiateAuthorizationTranBtn', function () {
            events.initiateTransaction();
            tranAuthorizationModal.modal('show');
        });
    },
    onFormSubmit: () => {
        approveTranForm.submit(function (e) {
                e.preventDefault();
                events.saveMerchant();
            }
        );
    },
    modalEvents: () => {
        tranAuthorizationModal.on('hidden.bs.modal', function (e) {
            toggleProperty('authorizeTranBtn', 'disabled', 'disabled', true);
            toggleElementVisibility('authProcessingDisplayDiv', true);
            toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv']);
            toggleElementVisibility('authSpinnerDiv', true);
            manageElementClass(authSpinnerText, 'text-primary', true);
            manageElementClass(authSpinnerText, 'text-danger');
            authSpinnerText.text("Processing...");
        })
    },
    initializeUtils: () => {
        HSBsValidation.init('.js-validate', {
            onSubmit: data => {
            }
        });

        HSCore.components.HSMask.init('.js-input-mask');
    }
}

const events = {
    cancelTransaction: () => {
        let URL = '/api/transaction/cancel';
        let httpMethod = 'POST';
        const successNote = 'Transaction was successfully cancelled';
        const cancelTranRequest = helper.getActionRequest();

        if (!isNullOrUndefined(cancelTranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(cancelTranRequest),
                beforeSend: function (msg) {
                    toggleProperty('cancelTranBtn', 'disabled', true);
                },
                success: function (response) {
                    displayToaster('Request processed', successNote, 'success');
                },
                error: function (response) {
                    displayToaster('Request failed', response.responseText, 'error');
                },
                complete: function (data) {
                    toggleProperty('cancelTranBtn', 'disabled');
                }
            });
        }
    },
    downloadTranConfirmation: () => {
        let url = `/api/transaction/${transactionId}`;
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            alert('Please allow popups for this website');
        }
    },
    initiateTransaction: () => {
        let URL = '/api/transaction/initiate/approval';
        let httpMethod = 'POST';
        const tranRequest = helper.getActionRequest();

        if (!isNullOrUndefined(tranRequest)) {
            $.ajax({
                type: httpMethod,
                url: URL,
                contentType: "application/json; charset=utf-8",
                data: JSON.stringify(tranRequest),
                beforeSend: function (msg) {
                },
                success: function (response) {
                    if (isSuccessfulResponse(response)) {
                        verificationCodeSpan.text(response.reference);
                        actionIdHiddenInput.val(response.actionId);
                        tokenReferenceHiddenInput.val(response.reference);
                        toggleElementsVisibility(['authReferenceDisplayDiv', 'authInputDisplayDiv'], true);
                        toggleElementVisibility('authProcessingDisplayDiv');
                        toggleProperty('authorizeTranBtn', 'disabled');
                        twoStepCodeInput1.focus();
                    } else {
                        toggleElementVisibility('authSpinnerDiv');
                        manageElementClass(authSpinnerText, 'text-primary');
                        manageElementClass(authSpinnerText, 'text-danger', true);
                        authSpinnerText.text(response.responseDescription);
                    }
                },
                error: function (response) {
                    toggleElementVisibility('authSpinnerDiv');
                    manageElementClass(authSpinnerText, 'text-primary');
                    manageElementClass(authSpinnerText, 'text-danger', true);
                    authSpinnerText.text(response.responseText);
                }
            });
        }
    },
}

const helper = {
    getActionRequest: () => {
        return {
            requestId: transactionId
        }
    }

}

$(document).ready(function () {
    setup.bindUI();
    setup.modalEvents();
    setup.onClickEvents();
    setup.initializeUtils();
    setup.initializeStickyBlock();
});
