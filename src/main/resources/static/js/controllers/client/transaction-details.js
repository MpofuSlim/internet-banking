let downloadPdfBtn;

const setup = {
    bindUI: () => {
        downloadPdfBtn = $('#downloadPdfBtn');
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

        $(document).on('click', '.downloadPdfBtn', function () {
            events.downloadTranConfirmation();
        });
    },
}

const events = {
    cancelTransaction: () => {
        let URL = '/api/transaction/cancel';
        let httpMethod = 'POST';
        const successNote = 'Transaction was successfully cancelled';
        const cancelTranRequest = helper.getTranCancelRequest();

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
    }
}

const helper = {
    getTranCancelRequest: () => {
        return {
            requestId: transactionId
        }
    }

}

$(document).ready(function () {
    setup.initializeStickyBlock();
    setup.onClickEvents();
});
