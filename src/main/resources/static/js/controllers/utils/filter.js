let tableElement, appliedFiltersDivElement, searchFilterLabel;
let reportType;

const accountsColumnsMap = {
    '0': 'FirstName',
    '1': 'LastName',
    '2': 'AccountNumber',
    '3': 'AccountType',
    '4': 'Balance',
    '5': 'LastUpdatedAt'
}
const statementColumnsMap = {
    '0': 'Date',
    '1': 'Description',
    '2': 'Reference',
    '3': 'Debit',
    '4': 'Credit',
    '5': 'Balance'
}

const fSetup = {
    bindUI: () => {
        appliedFiltersDivElement = $('#appliedFiltersDiv');
        searchFilterLabel = $('#searchFilterLabel');
    },
    columnFilterSync: () => {
        $(document).on('change', '.yadcf-filter', function () {
            const columnId = this.id.slice(-1);
            let filter = yadcf.exGetColumnFilterVal(tableElement, columnId);
            let columnName = accountsColumnsMap[columnId];

            if (reportType === 'Accounts Report'){
                columnName = accountsColumnsMap[columnId];
            } else  if (reportType === 'Statement Report'){
                columnName = statementColumnsMap[columnId];
            }

            fHelpers.trackColumnFilter(columnName, filter, filter !== '');
        });
    },
    setTableElement: (element) => {
        tableElement = element;
    },
    setReportType: (type) => {
        reportType = type;
    }
}

const fHelpers = {
    clearFilterDisplay: () => {
        appliedFiltersDivElement.html('');

        if (searchFilterLabel.is(":visible")) {
            searchFilterLabel.hide();
        }
    },
    trackColumnFilter: (columnName, filter, shouldAdd) => {
        if (!isNullOrUndefined(columnName)) {

            let spanId = `colF-${columnName}`;
            let spanElement = $(`#${spanId}`);

            if (shouldAdd === true) {
                searchFilterLabel.show();

                if (spanElement.length) {
                    spanElement.remove();
                }

                const columnSpan = `<span id="${spanId}" class="badge badge-primary m-2">${columnName}: ${filter}</span>`;
                fHelpers.addElementToDisplay(appliedFiltersDivElement, columnSpan);

            } else {
                if (spanElement.length) {
                    spanElement.remove();
                }

                if (appliedFiltersDivElement.html().length <= 0 ||
                    appliedFiltersDivElement.text().length <= 0) {
                    searchFilterLabel.hide();
                }
            }
        }
    },
    addElementToDisplay: (elementContainer, element) => {
        if (!isNullOrUndefined(elementContainer) && !isNullOrUndefined(element)) {
            if (elementContainer.is(":visible")) {
                elementContainer.append(element);
            }
        }
    }
}


$(document).ready(function () {
    fSetup.bindUI();
    fSetup.columnFilterSync();
});
