let beneficiariesDataTable;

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
            {data: 'name'},
            {data: 'accountNumber'},
            {
                data: 'currency',
                render: function (data) {
                    return data ? data : '-';
                }
            },
            {
                data: 'type',
                render: function (data) {
                    return toTitleCase(data.replaceAll('_', ' '));
                }
            },
            {
                data: 'status',
                render: function (data) {
                    return getBeneficiaryStatusBadge(data);
                }
            },
            {
                data: 'id',
                orderable: false,
                render: function (data) {
                    return '<a href="/back-office/clients/corporates/' + clientId + '/beneficiaries/' + data +
                        '" class="btn btn-sm btn-white"><i class="bi bi-eye me-1"></i>View</a>';
                }
            }
        ];

        beneficiariesDataTable = initServerSideDataTable(
            '#clientBeneficiariesDataTable',
            `/api/back-office/client/${clientId}/beneficiary/paginated`,
            columns,
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
    }
};
