/**
 * Back Office Telegraphic Transfer Details — review workflow handlers.
 * The action buttons reveal per review status once the review loads; the server
 * (BackOfficeReviewService) remains the authority on roles, from-states and maker-checker.
 */

let processForm, processSubmitBtn, processCancelBtn, processCommentInput;
let approveForm, approveSubmitBtn, approveCancelBtn, approveCommentInput;
let rejectForm, rejectSubmitBtn, rejectCancelBtn, rejectReasonInput;
let requestInfoForm, requestInfoSubmitBtn, requestInfoCancelBtn, requestInfoMessageInput;
let resumeForm, resumeSubmitBtn, resumeCancelBtn, resumeCommentInput;
let noteForm, noteSubmitBtn, noteCancelBtn, noteInput, noteClientVisibleSwitch;

const setup = {
    bindUI: () => {
        processForm = $('#processForm');
        processSubmitBtn = $('#processSubmitBtn');
        processCancelBtn = $('#processCancelBtn');
        processCommentInput = $('#processCommentInput');
        approveForm = $('#approveForm');
        approveSubmitBtn = $('#approveSubmitBtn');
        approveCancelBtn = $('#approveCancelBtn');
        approveCommentInput = $('#approveCommentInput');
        rejectForm = $('#rejectForm');
        rejectSubmitBtn = $('#rejectSubmitBtn');
        rejectCancelBtn = $('#rejectCancelBtn');
        rejectReasonInput = $('#rejectReasonInput');
        requestInfoForm = $('#requestInfoForm');
        requestInfoSubmitBtn = $('#requestInfoSubmitBtn');
        requestInfoCancelBtn = $('#requestInfoCancelBtn');
        requestInfoMessageInput = $('#requestInfoMessageInput');
        resumeForm = $('#resumeForm');
        resumeSubmitBtn = $('#resumeSubmitBtn');
        resumeCancelBtn = $('#resumeCancelBtn');
        resumeCommentInput = $('#resumeCommentInput');
        noteForm = $('#noteForm');
        noteSubmitBtn = $('#noteSubmitBtn');
        noteCancelBtn = $('#noteCancelBtn');
        noteInput = $('#noteInput');
        noteClientVisibleSwitch = $('#noteClientVisibleSwitch');
    },
    bindEvents: () => {
        processForm.on('submit', function (e) {
            e.preventDefault();
            events.workflowAction('process', '#processModal', processSubmitBtn, processCancelBtn,
                {comment: processCommentInput.val().trim()}, 'Request sent to the supervisor for approval');
        });

        approveForm.on('submit', function (e) {
            e.preventDefault();
            events.workflowAction('approve', '#approveModal', approveSubmitBtn, approveCancelBtn,
                {comment: approveCommentInput.val().trim()}, 'Request approved — the client has been notified');
        });

        rejectForm.on('submit', function (e) {
            e.preventDefault();
            if (!e.target.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            events.workflowAction('reject', '#rejectModal', rejectSubmitBtn, rejectCancelBtn,
                {reason: rejectReasonInput.val().trim()}, 'Request rejected — the client has been notified');
        });

        requestInfoForm.on('submit', function (e) {
            e.preventDefault();
            if (!e.target.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            events.workflowAction('request-info', '#requestInfoModal', requestInfoSubmitBtn, requestInfoCancelBtn,
                {message: requestInfoMessageInput.val().trim()}, 'Information requested from the client');
        });

        resumeForm.on('submit', function (e) {
            e.preventDefault();
            if (!e.target.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            events.workflowAction('resume', '#resumeModal', resumeSubmitBtn, resumeCancelBtn,
                {comment: resumeCommentInput.val().trim()}, 'Review resumed');
        });

        noteForm.on('submit', function (e) {
            e.preventDefault();
            if (!e.target.checkValidity()) {
                $(this).addClass('was-validated');
                return;
            }
            events.workflowAction('notes', '#noteModal', noteSubmitBtn, noteCancelBtn,
                {
                    note: noteInput.val().trim(),
                    visibility: noteClientVisibleSwitch.is(':checked') ? 'CLIENT_VISIBLE' : 'INTERNAL'
                }, 'Note added');
        });

        $('#downloadApplicationBtn').on('click', function () {
            events.downloadApplication();
        });
        // SWIFT / IBAN / reference copy links use the app-wide `.copy-id-btn` handler in
        // helper.js — reviewers key these into the SWIFT system, so one-click copy removes a
        // transcription-error path. No page-level wiring needed.
    },
    initializeComponents: () => {
        HSBsValidation.init('.js-validate');
        // Keep the actions + documents column in view while the long request/timeline scrolls
        // (desktop only — the data-attribute breakpoint keeps it static on mobile).
        if (typeof HSStickyBlock !== 'undefined') {
            new HSStickyBlock('.js-sticky-block', {});
        }
    }
};

const events = {
    workflowAction: (action, modalSelector, submitBtn, cancelBtn, payload, successNote) => {
        disableFormSubmit(true, submitBtn);
        disableFormSubmit(true, cancelBtn);

        $.ajax({
            type: 'POST',
            url: '/api/back-office/transactions/telegraphic-transfer/' + transactionId + '/' + action,
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify(payload),
            success: function () {
                $(modalSelector).modal('hide');
                displayToaster('Request processed', successNote, 'success');
                reloadPage();
            },
            error: function (xhr) {
                $(modalSelector).modal('hide');
                const message = getSafeErrorMessage(xhr, 'Failed to process the request');
                displayToaster('Request failed', message, 'error');
            },
            complete: function () {
                disableFormSubmit(false, submitBtn);
                disableFormSubmit(false, cancelBtn);
            }
        });
    },

    loadReview: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/transactions/telegraphic-transfer/' + transactionId + '/review',
            success: function (review) {
                helper.renderStatusBadge(review.status);
                helper.toggleActions(review.status);
                helper.renderTimeline(review.reviewEvents || []);
                // How long the request has been in the queue — quick triage cue.
                if (review.created) {
                    $('#submittedAge').text('· ' + moment(review.created).fromNow());
                    $('#keyFactAge').text(moment(review.created).fromNow());
                }
            },
            error: function (xhr) {
                displayToaster('Request failed',
                    getSafeErrorMessage(xhr, 'Failed to load the review'), 'error');
                toggleElementVisibility('telegraphicTransferTimelineEmptyDiv', true);
            }
        });
    },

    downloadApplication: () => {
        // Streamed PDF — open in a new tab so the browser handles the download (same as the CSV export).
        const url = '/api/back-office/transactions/telegraphic-transfer/' + transactionId + '/telegraphic-transfer-application';
        const win = window.open(url, '_blank');
        if (win) {
            win.focus();
        } else {
            displayToaster('Request failed', 'Please allow popups for this website', 'error');
        }
    },

    loadAttachments: () => {
        $.ajax({
            type: 'GET',
            url: '/api/back-office/attachments?ownerType=TRANSACTION&ownerId=' + transactionId,
            success: function (response) {
                helper.renderAttachments(response || []);
            },
            error: function (xhr) {
                displayToaster('Request failed',
                    getSafeErrorMessage(xhr, 'Failed to load supporting documents'), 'error');
            }
        });
    }
};

const helper = {
    renderStatusBadge: (status) => {
        // Shared map (helper.js) so the badge colours match the list page exactly.
        $('#telegraphicTransferReviewStatusBadge').html(getBackOfficeReviewStatusBadge(status));
    },

    toggleActions: (status) => {
        // Visibility per workflow state — sec:authorize on the buttons already removed any
        // the user's role can never use, so reveal only the ones actually present (otherwise
        // toggling a server-omitted button logs a spurious "element not found" error).
        var reveal = (ids) => ids.filter(id => document.getElementById(id))
            .forEach(id => toggleElementVisibility(id, true));
        switch (status) {
            case 'PENDING_PROCESSING':
                reveal(['processBtn', 'requestInfoBtn', 'rejectBtn']);
                break;
            case 'PENDING_APPROVAL':
                reveal(['approveBtn', 'requestInfoBtn', 'rejectBtn']);
                break;
            case 'PENDING_CLIENT_ACTION':
                reveal(['resumeBtn', 'rejectBtn']);
                break;
            default:
                toggleElementVisibility('telegraphicTransferNoActionsDiv', true);
        }
    },

    renderTimeline: (timelineEvents) => {
        var list = $('#telegraphicTransferTimelineList').empty();
        if (!timelineEvents.length) {
            toggleElementVisibility('telegraphicTransferTimelineEmptyDiv', true);
            return;
        }
        var labels = {
            OPENED: 'Opened',
            PROCESSED: 'Processed',
            APPROVED: 'Approved',
            REJECTED: 'Rejected',
            CLIENT_ACTION_REQUESTED: 'Information requested',
            RESUMED: 'Resumed',
            NOTE: 'Note'
        };
        var icons = {
            OPENED: 'bi-flag text-primary',
            PROCESSED: 'bi-check2-circle text-info',
            APPROVED: 'bi-patch-check-fill text-success',
            REJECTED: 'bi-x-circle-fill text-danger',
            CLIENT_ACTION_REQUESTED: 'bi-question-circle text-warning',
            RESUMED: 'bi-play-circle text-info',
            NOTE: 'bi-journal-text text-muted'
        };

        timelineEvents.forEach(function (e) {
            var row = $('<div class="d-flex align-items-start py-2 border-bottom"/>');
            row.append($('<div class="me-3 pt-1"/>').html(
                '<i class="bi ' + (icons[e.eventType] || 'bi-circle text-muted') + '"></i>'));
            var body = $('<div class="flex-grow-1"/>');
            var header = $('<div/>')
                .append($('<span class="fw-semibold"/>').text(
                    labels[e.eventType] || e.eventType.replaceAll('_', ' ')))
                .append($('<span class="text-muted"/>').text(' — ' + (e.actorName || 'System')));
            if (e.visibility === 'CLIENT_VISIBLE') {
                header.append($('<span class="badge bg-soft-info text-info ms-2"/>').text('CLIENT VISIBLE'));
            }
            body.append(header);
            if (e.message) {
                body.append($('<div class="text-dark"/>').text(e.message));
            }
            if (e.created) {
                body.append($('<small class="text-muted"/>').text(formatDate(e.created)));
            }
            row.append(body);
            list.append(row);
        });
    },

    renderAttachments: (attachments) => {
        // Compact, scannable rows (icon · name · size · preview/download) rather than tall
        // centred blocks — a TT can carry up to 10 documents and the reviewer needs to skim
        // them, not scroll past them.
        var list = $('#attachmentsList').empty();
        if (!attachments.length) {
            toggleElementVisibility('attachmentsEmpty', true);
            return;
        }
        toggleElementVisibility('attachmentsEmpty');
        var group = $('<ul class="list-group list-group-flush"/>');
        attachments.forEach(function (a) {
            var preview = '/api/back-office/attachments/' + a.id + '/download?preview=true';
            var download = '/api/back-office/attachments/' + a.id + '/download';
            var icon = a.contentType === 'application/pdf'
                ? 'bi-file-earmark-pdf-fill text-danger'
                : 'bi-file-earmark-image-fill text-primary';
            var row = $('<li class="list-group-item px-0 d-flex align-items-center gap-2"/>');
            row.append($('<i class="fs-3 flex-shrink-0"/>').addClass(icon));
            var meta = $('<div class="flex-grow-1" style="min-width:0;"/>');
            meta.append($('<span class="d-block text-dark fw-semi-bold text-truncate"/>')
                .text(a.originalFileName).attr('title', a.originalFileName));
            // Lead with what the client SAYS the document is, so a reviewer can find the invoice
            // without opening every file. Unlabelled documents simply omit it.
            meta.append($('<small class="text-muted"/>')
                .text([telegraphicDocumentTypeLabel(a.documentType),
                    humaniseContentType(a.contentType), formatBytes(a.sizeBytes)]
                    .filter(Boolean).join(' · ')));
            row.append(meta);
            var actions = $('<div class="d-flex gap-1 flex-shrink-0"/>');
            actions.append('<a class="btn btn-soft-info btn-sm" target="_blank" title="Preview" ' +
                'aria-label="Preview document" href="' + preview + '"><i class="bi-eye"></i></a>');
            actions.append('<a class="btn btn-soft-success btn-sm" title="Download" ' +
                'aria-label="Download document" href="' + download + '"><i class="bi-download"></i></a>');
            row.append(actions);
            group.append(row);
        });
        list.append(group);
    }
};
// formatBytes is provided globally by helper.js

function humaniseContentType(ct) {
    switch (ct) {
        case 'application/pdf': return 'PDF';
        case 'image/jpeg':      return 'JPEG';
        case 'image/png':       return 'PNG';
        default:                return ct;
    }
}

$(document).ready(function () {
    setup.bindUI();
    setup.bindEvents();
    setup.initializeComponents();
    initializeCsrf();
    events.loadReview();
    events.loadAttachments();
});
