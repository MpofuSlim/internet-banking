// Back-office UI controller for approval tiers + change history. Members live directly on
// each tier (no separate "approver groups" concept). Models corporate-users.js patterns.

(function () {

    var clientId = $('#clientId').val();
    var authType = $('#authType').val();
    var currencies = ['USD', 'ZWG'];
    var clientUsersCache = [];                // [{id, firstName, lastName, email}]
    var tierCardSeq = 0;                      // monotonic id source for per-card view/edit body IDs
    var dirty = false;                        // unsaved tier edits pending the Save button

    // --- unsaved-changes tracking --------------------------------------------
    // Tier edits/adds/deletes only touch the DOM; nothing persists until "Save
    // Configuration". Track that gap so ops get a visible badge + a navigate-away guard.

    function markDirty() {
        if (dirty) return;
        dirty = true;
        toggleElementVisibility('unsavedTiersBadge', true);
    }

    function clearDirty() {
        dirty = false;
        toggleElementVisibility('unsavedTiersBadge');
    }

    $(window).on('beforeunload', function () {
        if (dirty) return 'You have unsaved approval-tier changes. Leave without saving?';
    });

    // --- bootstrap -----------------------------------------------------------

    $(function () {
        if (authType !== 'TIERED') {
            toggleElementVisibility('authTypeBanner', true);
        }
        loadSettings();
        loadClientUsers().then(function () {
            loadTiers();
        });
        initHistoryTable();
        wireEvents();
    });

    function wireEvents() {
        $('#addTierRowBtn').on('click', function () { addTierRow(null); markDirty(); });
        $('#saveTiersBtn').on('click', saveTiers);
        $('#parallelApprovalToggle').on('change', saveSettings);
    }

    // --- mode settings -------------------------------------------------------

    function loadSettings() {
        $.ajax({
            url: '/api/back-office/client/' + clientId + '/approval-tiers/settings',
            method: 'GET',
            success: function (s) {
                $('#parallelApprovalToggle').prop('checked', !!(s && s.parallelApproval));
                refreshModeSummary();
            }
        });
    }

    function saveSettings() {
        var parallel = $('#parallelApprovalToggle').is(':checked');
        $.ajax({
            url: '/api/back-office/client/' + clientId + '/approval-tiers/settings',
            method: 'PUT',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({parallelApproval: parallel}),
            success: function () {
                displayToaster('Saved', 'Approval mode updated', 'success');
                refreshModeSummary();
            },
            error: function (xhr) {
                $('#parallelApprovalToggle').prop('checked', !parallel);
                refreshModeSummary();
                displayToaster('Request failed',
                        getSafeErrorMessage(xhr, 'Failed to update approval mode'), 'error');
            }
        });
    }

    function refreshModeSummary() {
        var parallel = $('#parallelApprovalToggle').is(':checked');
        var tierCount = $('#tiersContainer').children('.tier-row').length;
        var $badge = $('#modeSummaryBadge'), $dot = $('#modeSummaryDot'), $label = $('#modeSummaryLabel');
        $badge.removeClass('bg-soft-info text-info bg-soft-primary text-primary');
        $dot.removeClass('bg-info bg-primary');
        if (parallel) {
            $badge.addClass('bg-soft-info text-info');
            $dot.addClass('bg-info');
            $label.text('PARALLEL');
        } else {
            $badge.addClass('bg-soft-primary text-primary');
            $dot.addClass('bg-primary');
            $label.text('SEQUENTIAL');
        }
        $('#modeSummaryTierCount').text(tierCount + ' of 5');
    }

    // --- client users (members source) ---------------------------------------

    function loadClientUsers() {
        return $.ajax({
            url: '/api/back-office/client/' + clientId + '/user/paginated',
            method: 'GET',
            data: {draw: 0, start: 0, length: 200, search: ''}
        }).then(function (page) {
            clientUsersCache = (page && page.data) ? page.data : [];
        }, function () {
            clientUsersCache = [];
        });
    }

    // --- tiers ---------------------------------------------------------------

    function loadTiers() {
        $.ajax({
            url: '/api/back-office/client/' + clientId + '/approval-tiers',
            method: 'GET',
            success: function (tiers) {
                $('#tiersContainer').empty();
                (tiers || []).forEach(function (t) { addTierRow(t); });
                if (!(tiers || []).length) addTierRow(null);
                refreshModeSummary();
                clearDirty();   // freshly loaded state is the saved baseline
            },
            error: function (xhr) {
                displayToaster('Request failed',
                        getSafeErrorMessage(xhr, 'Failed to load approval tiers'), 'error');
            }
        });
    }

    // No existing in-place edit-toggle precedent in the project — closest analog is the
    // default-view-vs-step-flow toggle in corporate-zimra.html. New pattern intentionally
    // introduced because ops staff usually just want to read the tier config.
    function addTierRow(tier) {

        var $rows = $('#tiersContainer').children('.tier-row');
        var nextLevel = $rows.length + 1;
        if (nextLevel > 5) {
            displayToaster('Limit reached', 'Maximum of 5 tiers supported', 'error');
            return;
        }
        var tierLevel = tier ? tier.tierLevel : nextLevel;
        var cardSeq = ++tierCardSeq;
        var viewBodyId = 'tier-view-' + cardSeq;
        var editBodyId = 'tier-edit-' + cardSeq;

        var $card = $('<div class="card mb-3 tier-row"/>')
                .attr('data-tier-id', tier ? tier.id : '')
                .attr('data-card-seq', cardSeq);

        // Header
        var $header = $('<div class="card-header card-header-content-md-between py-2"/>');
        var $title = $('<h5 class="card-header-title mb-0 d-flex align-items-center"/>');
        $title.append($('<span class="badge bg-soft-primary text-primary me-2 tier-badge"/>').text('Tier ' + tierLevel));
        $title.append($('<span class="tier-title-text fw-semibold"/>').text(tier && tier.name ? tier.name : 'New tier'));
        $header.append($title);

        var $headerRight = $('<div class="d-flex align-items-center"/>');
        $headerRight.append($('<span class="badge bg-soft-secondary text-secondary me-2 tier-status-pill"/>').text('—'));
        $headerRight.append($('<button class="btn btn-soft-secondary btn-sm me-1 tier-edit-toggle" type="button"/>')
                .html('<i class="bi-pencil"></i> Edit'));
        $headerRight.append($('<button class="btn btn-soft-danger btn-sm" type="button"/>')
                .html('<i class="bi-trash me-1"></i> Remove')
                .attr('title', 'Remove tier')
                .on('click', function () {
                    confirmationPrompt(function () {
                        $card.remove();
                        renumberTiers();
                        markDirty();
                    }, 'Remove tier', 'Remove this tier? It is deleted once you click Save Configuration.');
                }));
        $header.append($headerRight);
        $card.append($header);

        // Hidden data backbone — source of truth for saveTiers().
        $card.append($('<input type="hidden" class="tier-level"/>').val(tierLevel));
        $card.append($('<input type="hidden" class="tier-name"/>').val(tier ? (tier.name || '') : ''));
        $card.append($('<input type="hidden" class="tier-required"/>').val(tier ? tier.requiredApprovals : 1));
        currencies.forEach(function (cur) {
            var existing = tier && (tier.limits || []).filter(function (l) { return l.currency === cur; })[0];
            $card.append($('<input type="hidden" class="tier-limit"/>')
                    .attr('data-currency', cur)
                    .val(existing ? existing.maxAmount : ''));
        });
        var existingMemberIds = new Set();
        if (tier && tier.members) tier.members.forEach(function (m) { existingMemberIds.add(m.userId); });
        clientUsersCache.forEach(function (u) {
            $card.append($('<input type="checkbox" class="tier-member-check d-none"/>')
                    .attr('value', u.id)
                    .prop('checked', existingMemberIds.has(u.id)));
        });

        // View mode body — list-group read-only summary
        var $view = $('<div class="tier-view-body card-body py-2"/>').attr('id', viewBodyId);
        $view.append(buildViewSummary($card));
        $card.append($view);

        // Edit mode body — compact form, hidden by default
        var $edit = $('<div class="tier-edit-body card-body d-none"/>').attr('id', editBodyId);
        $edit.append(buildEditForm($card));
        $card.append($edit);

        // Toggle handler
        $card.find('.tier-edit-toggle').on('click', function () { toggleTierEdit($card); });

        $('#tiersContainer').append($card);
        updateTierStatusPill($card);
        refreshModeSummary();   // keep the "X of 5" badge in step with the actual card count
        // New (no tier id) opens in edit mode straight away
        if (!tier) toggleTierEdit($card);
    }

    function toggleTierEdit($card) {
        var viewId = $card.find('.tier-view-body').attr('id');
        var editId = $card.find('.tier-edit-body').attr('id');
        var $btn   = $card.find('.tier-edit-toggle');
        var entering = !isElementVisible(editId);
        if (entering) {
            // entering edit mode: refresh form from hidden state. The toggle only expands/
            // collapses the card — it never persists. "Collapse" (not "Done") so ops don't
            // mistake it for a save; persistence is the explicit "Save Configuration" button.
            $card.find('.tier-edit-body').empty().append(buildEditForm($card));
            toggleElementVisibility(viewId);
            toggleElementVisibility(editId, true);
            $btn.html('<i class="bi-chevron-up"></i> Collapse');
        } else {
            toggleElementVisibility(editId);
            toggleElementVisibility(viewId, true);
            $card.find('.tier-view-body').empty().append(buildViewSummary($card));
            $btn.html('<i class="bi-pencil"></i> Edit');
        }
    }

    // Compact view summary: left-aligned approver chips + a 3-column stat row. The old
    // full-width list-group rows (label far-left, value far-right) left a huge dead gap
    // across the wide back-office card — this keeps the eye-travel short.
    function buildViewSummary($card) {
        var $wrap = $('<div/>');

        // Approvers — chips sit immediately under the label, left-aligned
        var checkedIds = new Set();
        $card.find('.tier-member-check:checked').each(function () { checkedIds.add($(this).val()); });
        var $approvers = $('<div class="mb-3"/>');
        $approvers.append($('<div class="text-muted small mb-1"/>').text('Approvers'));
        var $chips = $('<div class="d-flex flex-wrap gap-2"/>');
        if (!checkedIds.size) {
            $chips.append($('<span class="badge bg-soft-danger text-danger"/>').text('None'));
        } else {
            clientUsersCache.forEach(function (u) {
                if (!checkedIds.has(u.id)) return;
                $chips.append(approverChip(userFullName(u)));
            });
        }
        $approvers.append($chips);
        $wrap.append($approvers);

        // Stats — Approvals required + per-currency limits in a tight column row
        var required = parseInt($card.find('.tier-required').val(), 10) || 1;
        var $stats = $('<div class="row g-3"/>');
        $stats.append(statCol('Approvals required', required + (required === 1 ? ' approval' : ' approvals')));
        currencies.forEach(function (cur) {
            var v = $card.find('.tier-limit[data-currency="' + cur + '"]').val();
            $stats.append(statCol(cur + ' max amount', v ? formatMoney(cur, v) : '—'));
        });
        $wrap.append($stats);

        return $wrap;
    }

    function statCol(label, value) {
        return $('<div class="col-sm-4"/>')
                .append($('<div class="text-muted small"/>').text(label))
                .append($('<div class="fw-semibold"/>').text(value));
    }

    function buildEditForm($card) {
        var rowKey = $card.attr('data-tier-id') || ('new-' + $card.index());
        var $wrap = $('<div/>');

        // Tier definition — name + the three short numeric fields in ONE dense row (none need half
        // the card). align-items-end keeps inputs aligned even where a narrow label wraps. Mirrors
        // the read-only summary's stat columns, so edit and view read the same.
        var $defRow = $('<div class="row g-2 align-items-end mb-3"/>');
        $defRow.append($('<div class="col-md-4"/>')
                .append($('<label class="form-label form-label-sm small text-muted"/>').text('Tier Name'))
                .append($('<input type="text" class="form-control form-control-sm tier-name-edit" maxlength="100"/>')
                        .attr('placeholder', 'e.g. Operations / Executive')
                        .val($card.find('.tier-name').val())));
        $defRow.append($('<div class="col-md-2"/>')
                .append($('<label class="form-label form-label-sm small text-muted"/>').text('Approvals Required'))
                .append($('<input type="number" class="form-control form-control-sm tier-required-edit" min="1"/>')
                        .val($card.find('.tier-required').val())));
        currencies.forEach(function (cur) {
            var v = $card.find('.tier-limit[data-currency="' + cur + '"]').val();
            var $col = $('<div class="col-md-3"/>');
            $col.append($('<label class="form-label form-label-sm small text-muted"/>').text(cur + ' max amount'));
            var $ig = $('<div class="input-group input-group-sm"/>');
            $ig.append($('<span class="input-group-text"/>').text(cur));
            $ig.append($('<input type="number" step="0.01" min="0.01" class="form-control form-control-sm tier-limit-edit"/>')
                    .attr('data-currency', cur)
                    .val(v));
            $col.append($ig);
            $defRow.append($col);
        });
        $wrap.append($defRow);

        // Approvers (who can sign off) — full-width at the end: the chip list is variable-height and
        // wraps, so it belongs below the compact definition row rather than pushing it around.
        $wrap.append($('<label class="form-label form-label-sm small text-muted mb-1"/>').text('Approvers'));
        var $chipRow = $('<div class="tier-chip-row d-flex flex-wrap gap-2 mb-2"/>');
        $wrap.append($chipRow);
        var $pickerWrap = $('<div class="d-flex gap-2 align-items-center"/>');
        var $picker = $('<select class="form-select form-select-sm tier-approver-picker" style="max-width:300px;"/>');
        $picker.append('<option value="">+ Add approver…</option>');
        $pickerWrap.append($picker);
        $wrap.append($pickerWrap);

        // Wire edit inputs back to hidden state on change so save reads the right values
        $wrap.find('.tier-name-edit').on('input', function () {
            $card.find('.tier-name').val($(this).val());
            $card.find('.tier-title-text').text($(this).val() || 'New tier');
            markDirty();
        });
        $wrap.find('.tier-required-edit').on('change input', function () {
            $card.find('.tier-required').val($(this).val());
            updateTierStatusPill($card);
            refreshChipRow($card, $chipRow, $picker);
            markDirty();
        });
        $wrap.find('.tier-limit-edit').on('change input', function () {
            var $i = $(this);
            $card.find('.tier-limit[data-currency="' + $i.attr('data-currency') + '"]').val($i.val());
            markDirty();
        });
        $picker.on('change', function () {
            var uid = $(this).val();
            if (!uid) return;
            $card.find('.tier-member-check[value="' + uid + '"]').prop('checked', true);
            refreshChipRow($card, $chipRow, $picker);
            updateTierStatusPill($card);
            markDirty();
            $(this).val('');
        });

        refreshChipRow($card, $chipRow, $picker);
        return $wrap;
    }

    function refreshChipRow($card, $chipRow, $picker) {
        $chipRow.empty();
        var checked = new Set();
        $card.find('.tier-member-check:checked').each(function () { checked.add($(this).val()); });
        if (!checked.size) {
            $chipRow.append($('<span class="text-muted small"/>').text('No approvers selected yet.'));
        } else {
            clientUsersCache.forEach(function (u) {
                if (!checked.has(u.id)) return;
                var name = userFullName(u);
                var $chip = approverChip(name);   // shared chip; append the remove-X for edit mode
                var $x = $('<button class="btn btn-sm btn-ghost-danger p-0 ms-1" type="button" style="line-height:1;"/>')
                        .html('<i class="bi-x"></i>')
                        .on('click', function () {
                            $card.find('.tier-member-check[value="' + u.id + '"]').prop('checked', false);
                            refreshChipRow($card, $chipRow, $picker);
                            updateTierStatusPill($card);
                            markDirty();
                        });
                $chip.append($x);
                $chipRow.append($chip);
            });
        }
        // Rebuild dropdown options (only un-selected users)
        $picker.find('option').not(':first').remove();
        clientUsersCache.forEach(function (u) {
            if (checked.has(u.id)) return;
            $picker.append($('<option/>').val(u.id).text(userFullName(u) + (u.email ? ' (' + u.email + ')' : '')));
        });
    }

    function userFullName(u) {
        return ((u.firstName || '') + ' ' + (u.lastName || '')).trim() || u.username || u.email || '?';
    }

    function formatMoney(currency, val) {
        var n = parseFloat(val);
        if (!isFinite(n)) return '—';
        return currency + ' ' + n.toLocaleString(undefined, {minimumFractionDigits: 2, maximumFractionDigits: 2});
    }

    function updateTierStatusPill($card) {
        var memberCount = $card.find('.tier-member-check:checked').length;
        var required = parseInt($card.find('.tier-required').val(), 10) || 0;
        var $pill = $card.find('.tier-status-pill');
        // text-warning (#f5ca99, light) is unreadable on light backgrounds — use the theme's
        // own warning treatment (dark text on solid amber, per .text-bg-warning) for UNDER-STAFFED.
        $pill.removeClass('bg-soft-success text-success bg-warning text-dark bg-soft-danger text-danger bg-soft-secondary text-secondary');
        if (memberCount === 0) {
            $pill.addClass('bg-soft-danger text-danger').text('NEEDS APPROVERS');
        } else if (required > memberCount) {
            $pill.addClass('bg-warning text-dark').text('UNDER-STAFFED');
        } else {
            $pill.addClass('bg-soft-success text-success').text('READY');
        }
    }

    function renumberTiers() {
        $('#tiersContainer').children('.tier-row').each(function (idx) {
            $(this).find('.tier-level').val(idx + 1);
            $(this).find('.tier-badge').text('Tier ' + (idx + 1));
        });
        refreshModeSummary();
    }

    function saveTiers() {

        var tiers = [];
        $('#tiersContainer').children('.tier-row').each(function () {
            var $row = $(this);
            var tierId = $row.attr('data-tier-id');
            var limits = [];
            $row.find('.tier-limit').each(function () {
                var $i = $(this);
                if ($i.val()) {
                    limits.push({currency: $i.attr('data-currency'), maxAmount: parseFloat($i.val())});
                }
            });
            var memberIds = [];
            $row.find('.tier-member-check:checked').each(function () { memberIds.push($(this).val()); });
            tiers.push({
                id: tierId || null,
                tierLevel: parseInt($row.find('.tier-level').val(), 10),
                name: $row.find('.tier-name').val(),
                requiredApprovals: parseInt($row.find('.tier-required').val(), 10),
                memberIds: memberIds,
                limits: limits
            });
        });

        if (!tiers.length) {
            displayToaster('Request failed', 'At least one tier is required', 'error');
            return;
        }

        $.ajax({
            url: '/api/back-office/client/' + clientId + '/approval-tiers',
            method: 'PUT',
            contentType: 'application/json; charset=utf-8',
            data: JSON.stringify({tiers: tiers}),
            success: function () {
                clearDirty();
                displayToaster('Saved', 'Approval tier configuration saved', 'success');
                loadTiers();
                reloadHistoryTable();
            },
            error: function (xhr) {
                displayToaster('Request failed',
                        getSafeErrorMessage(xhr, 'Failed to save approval tiers'), 'error');
            }
        });
    }

    // --- history timeline ----------------------------------------------------

    var historyPageSize = 10;
    var historyStart    = 0;
    var historyTotal    = 0;

    function initHistoryTable() {
        historyStart = 0;
        $('#tierHistoryTimeline').empty();
        $('#tierHistoryTimeline').append(
                '<li class="step-item text-muted small text-center py-3" id="tierHistoryEmpty">' +
                'No configuration changes yet.</li>');
        loadHistoryPage(true);
        $('#loadMoreHistoryBtn').off('click').on('click', function () { loadHistoryPage(false); });
    }

    function loadHistoryPage(replace) {
        $.ajax({
            url: '/api/back-office/client/' + clientId + '/approval-tiers/history/paginated',
            method: 'GET',
            data: {draw: 0, start: historyStart, length: historyPageSize},
            success: function (page) {
                historyTotal = (page && page.recordsTotal) || 0;
                var rows = (page && page.data) || [];
                if (replace) {
                    $('#tierHistoryTimeline').empty();
                    if (!rows.length) {
                        $('#tierHistoryTimeline').append(
                                '<li class="step-item text-muted small text-center py-3">' +
                                'No configuration changes yet.</li>');
                    }
                }
                rows.forEach(function (r) { $('#tierHistoryTimeline').append(buildTimelineItem(r)); });
                historyStart += rows.length;
                if (historyStart >= historyTotal) toggleElementVisibility('loadMoreHistoryBtn');
                else toggleElementVisibility('loadMoreHistoryBtn', true);
            }
        });
    }

    function reloadHistoryTable() { initHistoryTable(); }

    function buildTimelineItem(r) {
        var summary = r.diffSummary || 'Configuration saved';
        var parts = summary.split(/;\s*/).filter(Boolean);
        var iconClass = inferTimelineIcon(parts.join(' '));
        var $li = $('<li class="step-item"/>');
        var $wrap = $('<div class="step-content-wrapper"/>');
        $wrap.append($('<span class="step-icon"/>').addClass(iconClass).html('<i class="bi-clock-history"></i>'));
        var $content = $('<div class="step-content"/>');
        $content.append($('<div class="step-title fw-semibold"/>').text(r.actorName || r.actorUserId || 'Unknown'));
        $content.append($('<div class="step-text small text-muted"/>').text(
                (r.created ? formatDate(r.created) : '') +
                (r.ipAddress ? ' • ' + r.ipAddress : '')));
        var $list = $('<ul class="list-unstyled mt-2 mb-0 small"/>');
        parts.forEach(function (p) {
            $list.append($('<li/>').html('<i class="bi-dot text-muted"></i> ').append(document.createTextNode(p.trim())));
        });
        $content.append($list);
        $wrap.append($content);
        $li.append($wrap);
        return $li;
    }

    function inferTimelineIcon(text) {
        var s = (text || '').toLowerCase();
        if (s.startsWith('initial')) return 'step-icon-soft-info';
        if (s.indexOf('removed') >= 0 && s.indexOf('added') < 0) return 'step-icon-soft-danger';
        if (s.indexOf('added') >= 0) return 'step-icon-soft-success';
        return 'step-icon-soft-dark';
    }

})();
