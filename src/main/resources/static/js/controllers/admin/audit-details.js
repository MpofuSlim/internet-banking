/*
 * The audit record modal, shared by the two screens that open one: the search table and the
 * dashboard's activity feed. Opening a record is itself an audited act (AUDIT_LOG_VIEWED), so it has
 * to behave identically wherever it is opened from — which it only does if there is one copy of it.
 *
 * Loaded before the page controller; the ~{admin/audit/fragments/audit-details-modal} fragment must
 * be on the page.
 */
const AuditDetails = {

    resultBadge: (result) => {
        const styles = {
            SUCCESS: 'bg-soft-success text-success',
            FAILURE: 'bg-soft-danger text-danger',
            DENIED: 'bg-soft-warning text-warning'
        };
        const style = styles[result] || 'bg-soft-secondary text-secondary';
        return `<span class="badge ${style}">${escapeHtml(result || '—')}</span>`;
    },

    /** Fetches one record and shows it. The GET is what the server records as AUDIT_LOG_VIEWED. */
    open: (id) => {
        $.ajax({
            type: 'GET',
            url: `/api/admin/audit/${id}`,
            success: function (response) {
                if (isNullOrUndefined(response)) {
                    displayToaster('Request failed', 'Audit record could not be loaded', 'error');
                    return;
                }
                AuditDetails.render(response);
                $('#auditDetailsModal').modal('show');
            },
            error: function (xhr) {
                const message = getSafeErrorMessage(xhr, 'Something went wrong loading the audit record');
                displayToaster('Request failed', message, 'error');
            }
        });
    },

    render: (record) => {
        $('#auditDetailWhen').text(record.created ? moment(record.created).format("DD MMM YYYY HH:mm") : '—');
        $('#auditDetailAction').text(record.action ? record.action.replaceAll('_', ' ') : '—');
        $('#auditDetailCategory').text(record.category ? record.category.replaceAll('_', ' ') : '—');
        $('#auditDetailResult').html(AuditDetails.resultBadge(record.result));
        $('#auditDetailUser').text(record.userFullName
            ? `${record.userFullName} (${record.username || '—'})`
            : (record.username || '—'));
        $('#auditDetailClient').text(record.participantName || '—');
        $('#auditDetailResource').text(record.resourceType
            ? `${record.resourceType} ${record.resourceId || ''}`.trim()
            : (record.resourceId || '—'));
        $('#auditDetailIpAddress').text(record.ipAddress || '—');
        // Show the humanised device; keep the raw User-Agent as the hover title for a forensic read.
        $('#auditDetailUserAgent').text(record.device || '—').attr('title', record.userAgent || '');
        // A session correlation ref, not a live id — safe to show, and it tells whether records share a login.
        $('#auditDetailSession').text(record.sessionRef || '—');
        $('#auditDetailFailureReason').text(record.failureReason || '—');

        // Details is JSON built by the server. Pretty-print it when it parses; show it verbatim when it
        // does not — never let a malformed record blank the whole modal. .text() throughout, so an
        // attacker-influenced value (a spoofed user agent, a crafted narration) cannot inject markup.
        let details = 'No further details recorded for this action.';
        if (record.details) {
            try {
                details = JSON.stringify(JSON.parse(record.details), null, 2);
            } catch (e) {
                details = record.details;
            }
        }
        $('#auditDetailDetails').text(details);
    }
}
