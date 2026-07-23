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
                    var sub = row.beneficiaryAccount ? '<small class="text-secondary d-block">' + escapeHtml(row.beneficiaryAccount) + '</small>' : '';
                    return (escapeHtml(data) || '-') + sub;
                }
            },
            {
                data: 'amount',
                className: 'text-end text-nowrap fw-semibold',
                render: function (data, type, row) {
                    if (data == null) return '-';
                    return formatAmount(data, row.currency ? row.currency + ' ' : undefined);
                }
            },
            {
                data: 'nextExecutionDate',
                render: function (data) {
                    return data ? moment(data).format('DD MMM YYYY') : '-';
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
                    return '<a href="/standing-orders/' + data + '" class="btn btn-sm btn-white">' +
                        '<i class="bi bi-eye me-1"></i>View</a>';
                }
            }
        ];

        standingOrdersDataTable = initServerSideDataTable(
            '#standingOrdersDataTable',
            '/api/client/standing-order/paginated',
            columns,
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'},
                createdRow: function (row, data) {
                    // Whole row opens the standing order; guards leave links/buttons and text selections alone.
                    $(row).css('cursor', 'pointer').on('click', function (e) {
                        if ($(e.target).closest('a, button').length) return;
                        if (window.getSelection().toString().length) return;
                        window.location.href = '/standing-orders/' + data.id;
                    });
                }
            }
        );
    }
};
