package zw.co.innbucks.online.banking.controller.api.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/approval-tiers")
public class ClientApprovalTierApiController {

	private final ActionService        actionService;
	private final ApprovalTierService  approvalTierService;

	// Read-only tier context by queued action id (belonging to the calling participant).
	// 404 if not found; empty body if the action isn't TIERED.
	@GetMapping("/action/{actionId}/context")
	ResponseEntity<TierContextDto> getContext(@PathVariable String actionId) {

		var queuedAction = actionService.getAndValidateAction(actionId, WebUtil.getParticipantId());
		return ResponseEntity.ok(approvalTierService.getTierContext(queuedAction, WebUtil.getUserId()));
	}

	// Read-only tier context by underlying resource id (transactionId, batchId, etc.). The
	// transaction-detail page knows its own id at render time; this saves a round-trip vs
	// looking up the action id first.
	@GetMapping("/resource/{resourceId}/context")
	ResponseEntity<TierContextDto> getContextByResource(@PathVariable String resourceId) {

		var queuedAction = actionService.getActionByResource(resourceId, WebUtil.getParticipantId());
		if (queuedAction.isEmpty()) {
			return ResponseEntity.ok(null);
		}
		return ResponseEntity.ok(approvalTierService.getTierContext(queuedAction.get(), WebUtil.getUserId()));
	}
}
