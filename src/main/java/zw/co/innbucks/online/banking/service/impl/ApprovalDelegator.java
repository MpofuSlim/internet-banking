package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.util.ResponseCodes;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Objects;
import java.util.Optional;

/**
 * Owns the approval-flow skeleton shared by every approvable resource (Transaction,
 * Batch, ServiceRequest, Beneficiary, StandingOrder):
 *
 * <pre>resolve action → load resource → eligibility gate → authorize → dispatch on outcome</pre>
 *
 * Services supply their variance through {@link Hooks} — decision tails, failure
 * contracts and lookups stay per-resource. The delegator fixes the ORDER and the
 * outcome dispatch, so a flow-level change (e.g. moving the external core-banking
 * call out of the approval transaction) lands in one place instead of five.
 */
@Component
@RequiredArgsConstructor
public class ApprovalDelegator {

	private final ActionService        actionService;
	private final AuthorizationService authorizationService;

	/**
	 * Per-resource variance points. {@code T} is the approvable entity; {@code R} the
	 * service's return type. Failure hooks either build the service's soft error
	 * response (Transaction/Batch/ServiceRequest) or throw ValidationException
	 * (Beneficiary/StandingOrder) — both existing contracts are preserved by the
	 * implementations, deliberately NOT unified here.
	 */
	public interface Hooks<T, R> {

		/** Resolve the queued action; empty routes to {@link #actionNotFound}. */
		Optional<QueuedAction> resolveAction(ActionApprovalRequest request);

		/** Load the resource the action points at; empty routes to {@link #resourceNotFound}. */
		Optional<T> loadResource(QueuedAction action, ActionApprovalRequest request);

		/** Resting statuses that may still be decided (typically INITIATED / PARTIALLY_APPROVED). */
		boolean isEligible(T resource);

		R actionNotFound(ActionApprovalRequest request);

		R resourceNotFound(QueuedAction action);

		R notEligible(T resource);

		R approved(T resource, ActionApprovalRequest request, ActionResponseDto authResponse);

		R partiallyApproved(T resource, ActionResponseDto authResponse);

		R rejected(T resource, ActionApprovalRequest request, ActionResponseDto authResponse);

		/** Authorization outcome that is none of 00/01/02 (forbidden, invalid state, …). */
		R unhandled(ActionResponseDto authResponse);
	}

	public <T, R> R process(ActionApprovalRequest request, Hooks<T, R> hooks) {

		var actionOptional = hooks.resolveAction(request);
		if (actionOptional.isEmpty()) {
			return hooks.actionNotFound(request);
		}

		var action = actionOptional.get();
		var resourceOptional = hooks.loadResource(action, request);
		if (resourceOptional.isEmpty()) {
			return hooks.resourceNotFound(action);
		}

		var resource = resourceOptional.get();
		if (!hooks.isEligible(resource)) {
			return hooks.notEligible(resource);
		}

		var authResponse = authorizationService.authorizeAction(request, action);
		var code = authResponse.getResponseCode();

		if (ResponseCodes.SUCCESS.equals(code)) {
			return hooks.approved(resource, request, authResponse);
		}
		if (ResponseCodes.PARTIALLY_APPROVED.equals(code)) {
			return hooks.partiallyApproved(resource, authResponse);
		}
		if (ResponseCodes.REJECTED.equals(code)) {
			return hooks.rejected(resource, request, authResponse);
		}
		return hooks.unhandled(authResponse);
	}

	/**
	 * Shared action resolution for the soft-failure flows (Transaction, Batch,
	 * ServiceRequest): approvals look up by actionId, rejections by resourceId. Both
	 * directions are scoped to the calling participant — the approval-path lookup was
	 * historically unscoped (actionService.get by id alone) and relied on downstream
	 * checks; mismatches now route to actionNotFound like any other miss.
	 */
	public Optional<QueuedAction> resolveParticipantScopedAction(ActionApprovalRequest request) {

		if (ApprovalStatus.APPROVED == request.getStatus()) {
			return actionService.get(request.getActionId())
					.filter(action -> Objects.equals(action.getClientId(), WebUtil.getParticipantId()));
		}
		return actionService.getActionByResource(request.getResourceId(), WebUtil.getParticipantId());
	}
}
