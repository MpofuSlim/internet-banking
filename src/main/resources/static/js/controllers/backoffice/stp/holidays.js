let holidaysDataTable, holidayModal, holidayForm;
let holidayDateInput, holidayNameInput;
let holidayFormSubmitBtn, holidayFormResetBtn;

const setup = {
    bindUI: () => {
        holidayModal = $('#holidayModal');
        holidayForm = $('#holidayForm');
        holidayDateInput = $('#holidayDate');
        holidayNameInput = $('#holidayName');
        holidayFormSubmitBtn = $('#holidayFormSubmitBtn');
        holidayFormResetBtn = $('#holidayFormResetBtn');
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
        // Tomorrow onwards - today's files may already be with TrustLink, and same-day holds are
        // an ops kill-switch, not a calendar entry. Mirrors the server-side rule.
        holidayDateInput.attr('min', moment().add(1, 'day').format('YYYY-MM-DD'));
    },
    loadData: () => {
        setup.initializeDataTable();
        events.loadBusinessDayStatus();
    },
    initializeDataTable: () => {
        initServerSideDataTable(
            '#holidaysDataTable',
            '/api/back-office/stp/holidays/paginated',
            helpers.tableColumns(),
            {
                ordering: false,
                pagination: 'datatablePagination',
                info: {totalQty: '#datatableWithPaginationInfoTotalQty'}
            }
        );
        // The init helper does not return the API; grab it by selector for row()/ajax.reload().
        holidaysDataTable = $('#holidaysDataTable').DataTable();
    },
    onFormSubmit: () => {
        holidayForm.submit(function (event) {
            event.preventDefault();

            if (event.target.checkValidity()) {
                events.saveHoliday();
            } else {
                $(this).addClass('was-validated');
            }
        });
    },
    modalEvents: () => {
        holidayModal.on('hidden.bs.modal', function () {
            holidayForm.removeClass('was-validated');
            holidayForm[0].reset();
        });
    },
    onClickEvents: () => {
        $('#addHolidayBtn').on('click', function () {
            holidayModal.modal('show');
        });

        // Server-side: the full holiday object lives in the DataTable's row data.
        $('#holidaysDataTable').on('click', '.deleteHoliday', function () {
            const holiday = holidaysDataTable.row($(this).closest('tr')).data();
            confirmationPrompt(
                () => events.deleteHoliday(holiday.id),
                'Remove holiday',
                `Remove "${holiday ? holiday.name : ''}" from the RTGS calendar? Outbound RTGS will run on that date.`);
        });
    }
}

const events = {
    loadBusinessDayStatus: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/stp/holidays/business-day-status',
            success: function (response) {
                helpers.renderBusinessDayStatus(response);
            },
            error: function () {
                // The strip is information, not a control — a failed read stays silent rather than
                // firing a toast the moment the page opens.
                toggleElementsVisibility(['businessDayStatus', 'businessDayWarning', 'businessDayInfo']);
            }
        });
    },
    saveHoliday: () => {
        const holiday = {
            date: holidayDateInput.val(),
            name: holidayNameInput.val()
        };

        $.ajax({
            type: 'POST',
            url: '/api/back-office/stp/holidays',
            contentType: "application/json; charset=utf-8",
            data: JSON.stringify(holiday),
            beforeSend: function () {
                disableFormSubmit(true, holidayFormSubmitBtn);
                disableFormSubmit(true, holidayFormResetBtn);
            },
            success: function () {
                holidayModal.modal('hide');
                displayToaster('Request processed', 'Holiday was added', 'success');
                holidaysDataTable.ajax.reload(null, false);
                events.loadBusinessDayStatus();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong adding the holiday');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, holidayFormSubmitBtn);
                disableFormSubmit(false, holidayFormResetBtn);
            }
        });
    },
    deleteHoliday: (holidayId) => {
        $.ajax({
            type: 'DELETE',
            url: `/api/back-office/stp/holidays/${holidayId}`,
            success: function () {
                displayToaster('Request processed', 'Holiday was removed', 'success');
                holidaysDataTable.ajax.reload(null, false);
                events.loadBusinessDayStatus();
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong removing the holiday');
                displayToaster('Request failed', message, 'error');
            }
        });
    }
}

const helpers = {
    canManageRtgsHolidays: () => document.getElementById('canManageRtgsHolidays') !== null,
    renderBusinessDayStatus: (status) => {
        if (isNullOrUndefined(status)) {
            toggleElementsVisibility(['businessDayStatus', 'businessDayWarning', 'businessDayInfo']);
            return;
        }

        const nextBusinessDay = isNullOrUndefined(status.nextBusinessDay)
            ? 'the next business day'
            : moment(status.nextBusinessDay).format("DD MMM YYYY");

        toggleElementVisibility('businessDayStatus', true);

        if (status.businessDay === true) {
            // Lead with today's answer - "Next business day: X" alone leaves the reader inferring
            // whether today itself counts, which is the one question the strip exists to settle.
            $('#businessDayInfoText').text(`Today is a business day — outbound RTGS runs. Next business day: ${nextBusinessDay}`);
            toggleElementVisibility('businessDayWarning');
            toggleElementVisibility('businessDayInfo', true);
            return;
        }

        const reason = isNullOrUndefined(status.holidayName) ? '' : `, ${status.holidayName}`;
        $('#businessDayWarningText')
            .text(`Today is a non-business day${reason}. Outbound RTGS is held until ${nextBusinessDay}.`);
        toggleElementVisibility('businessDayInfo');
        toggleElementVisibility('businessDayWarning', true);
    },
    // Past holidays are history — RTGS already held on them and nothing about them is actionable —
    // so their date and name render muted and upcoming dates carry the visual weight. Muted per
    // CELL, not per row: Bootstrap tables colour cells directly, so a tr-level class never lands.
    isPast: (date) => moment(date).isBefore(moment(), 'day'),
    muteIfPast: (html, date) => helpers.isPast(date) ? `<span class="text-muted">${html}</span>` : html,
    tableColumns: () => [
        {
            data: 'date',
            render: function (data) {
                return helpers.muteIfPast(moment(data).format("DD MMM YYYY"), data);
            }
        },
        {
            data: 'name',
            // render, not fnCreatedCell: DataTables writes the raw value through innerHTML BEFORE
            // createdCell runs, so a .text() there still lets markup in the name execute in transit.
            render: function (data, type, row) {
                return isNullOrUndefined(data) ? '' : helpers.muteIfPast(escapeHtml(data), row.date);
            }
        },
        {
            data: 'created',
            orderable: false,
            render: function (data) {
                return moment(data).format("DD MMM YYYY HH:mm");
            }
        },
        {
            data: 'id',
            orderable: false,
            render: function (data) {
                // read-only viewers get no action button — a Remove that only fails on click confuses staff
                if (!helpers.canManageRtgsHolidays()) {
                    return '<span class="text-muted small">View only</span>';
                }
                return `<button type="button" class="btn btn-sm btn-soft-danger deleteHoliday"
                        data-item-id="${data}"><i class="bi-trash"></i> Remove</button>`;
            }
        }
    ]
}

$(document).ready(function () {
    initializeCsrf();
    setup.bindUI();
    setup.initializeComponents();
    setup.onFormSubmit();
    setup.modalEvents();
    setup.onClickEvents();
    setup.loadData();
});
