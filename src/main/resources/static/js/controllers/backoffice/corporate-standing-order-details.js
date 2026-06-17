let executionsDataTable;

const TX_STATUS_MAP = {
    INITIATED:           {label: 'Initiated',           cssClass: 'bg-soft-primary text-primary'},
    PENDING_VERIFICATION:{label: 'Pending Verification',cssClass: 'bg-soft-info text-info'},
    AUTH_APPROVED:       {label: 'Approved',            cssClass: 'bg-soft-info text-info'},
    BULK_DEBIT_APPROVED: {label: 'Bulk Debit Approved', cssClass: 'bg-soft-info text-info'},
    PARTIALLY_APPROVED:  {label: 'Partially Approved',  cssClass: 'bg-soft-info text-info'},
    COMPLETED:           {label: 'Completed',           cssClass: 'bg-soft-success text-success'},
    REJECTED:            {label: 'Rejected',            cssClass: 'bg-soft-danger text-danger'},
    CANCELLED:           {label: 'Cancelled',           cssClass: 'bg-soft-secondary text-secondary'},
    ERROR:               {label: 'Error',               cssClass: 'bg-soft-danger text-danger'}
};

function getTxStatusBadge(status) {
    var entry = TX_STATUS_MAP[status] || {label: status, cssClass: 'bg-soft-secondary text-secondary'};
    return '<span class="badge ' + entry.cssClass + '">' + entry.label + '</span>';
}

$(document).ready(function () {
    initializeCsrf();
    initializeExecutionsTable();
});

function initializeExecutionsTable() {
    if (!standingOrderId || !clientId) return;
    if (!$('#executionsDataTable').length) return;

    const columns = [
        {
            data: 'created',
            render: function (data) {
                return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
            }
        },
        {data: 'reference', render: function (data) { return data || '-'; }},
        {
            data: 'amount',
            render: function (data, type, row) {
                if (data == null) return '-';
                return (row.currency ? row.currency + ' ' : '') + Number(data).toFixed(2);
            }
        },
        {
            data: 'status',
            render: function (data) {
                return getTxStatusBadge(data);
            }
        }
    ];

    executionsDataTable = initServerSideDataTable(
        '#executionsDataTable',
        '/api/back-office/client/' + clientId + '/standing-order/' + standingOrderId + '/executions',
        columns,
        {
            ordering: false,
            pagination: 'executionsPagination',
            entries: 'executionsEntries',
            info: {totalQty: '#executionsTotalQty'}
        }
    );
}
