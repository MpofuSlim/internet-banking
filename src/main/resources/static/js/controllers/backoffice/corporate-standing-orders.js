let standingOrdersDataTable;

$(document).ready(function () {
    initializeCsrf();
    setup.initializeDataTable();
});

const setup = {

    initializeDataTable: () => {
        const columns = [
            {
                data: 'created',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY HH:mm') : '-';
                }
            },
            {
                data: 'beneficiaryName',
                render: function (data, type, row) {
                    var sub = row.beneficiaryAccount
                        ? '<small class="text-secondary d-block">' + escapeHtml(row.beneficiaryAccount) + '</small>'
                        : '';
                    return (escapeHtml(data) || '-') + sub;
                }
            },
            {
                data: 'amount',
                render: function (data, type, row) {
                    if (data == null) return '-';
                    return (row.currency ? row.currency + ' ' : '') + Number(data).toFixed(2);
                }
            },
            {
                data: 'frequency',
                render: function (data) {
                    return data ? data.replaceAll('_', ' ') : '-';
                }
            },
            {
                data: 'nextExecutionDate',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY') : '-';
                }
            },
            {
                data: 'initiatorName',
                render: function (data) {
                    return data || '-';
                }
            },
            {
                data: 'status',
                render: function (data) {
                    return getStandingOrderStatusBadge(data);
                }
            },
            {
                data: 'id',
                orderable: false,
                render: function (data) {
                    return '<a href="/back-office/clients/corporates/' + clientId + '/standing-orders/' + data +
                        '" class="btn btn-sm btn-white"><i class="bi bi-eye me-1"></i>View</a>';
                }
            }
        ];

        standingOrdersDataTable = initServerSideDataTable(
            '#clientStandingOrdersDataTable',
            `/api/back-office/client/${clientId}/standing-order/paginated`,
            columns,
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
    }
};
