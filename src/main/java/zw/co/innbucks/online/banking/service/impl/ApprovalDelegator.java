package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.audit.ApprovalAuditActions;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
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
@Slf4j
@Component
@RequiredArgsConstructor
public class ApprovalDelegator {

	private final ActionService        actionService;
	private final AuthorizationService authorizationService;
	private final AuditEventPublisher  auditEventPublisher;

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
			// A decision arriving too late (someone else already approved, or it was cancelled) is worth
			// recording: it is how a race between two approvers shows up after the fact.
			auditRefused(action, request, "Resource is no longer eligible for approval");
			return hooks.notEligible(resource);
		}

		var authResponse = authorizationService.authorizeAction(request, action);
		var code = authResponse.getResponseCode();

		// Audited BEFORE the hook, deliberately. authorizeAction has already committed the approver's
		// decision in its own transaction — it HAPPENED, whatever the hook does next. The hook is the
		// downstream consequence (dispatch the money, notify, write the status), it can be slow, and it
		// records its own outcome. Auditing after it would stamp the approval with a later timestamp
		// than the failure it caused, so the trail would read "the transfer failed, then someone
		// approved it" — which is exactly what the first live run produced.
		if (ResponseCodes.SUCCESS.equals(code)) {
			auditDecision(action, request, Outcome.APPROVED, null);
			return hooks.approved(resource, request, authResponse);
		}
		if (ResponseCodes.PARTIALLY_APPROVED.equals(code)) {
			auditDecision(action, request, Outcome.VERIFIED, null);
			return hooks.partiallyApproved(resource, authResponse);
		}
		if (ResponseCodes.REJECTED.equals(code)) {
			auditDecision(action, request, Outcome.REJECTED, request.getMessage());
			return hooks.rejected(resource, request, authResponse);
		}

		auditRefused(action, request, authResponse.getResponseDescription());
		return hooks.unhandled(authResponse);
	}

	private enum Outcome {APPROVED, VERIFIED, REJECTED}

	/**
	 * Records the decision an approver actually made. Every approvable resource passes through here,
	 * so this is the ONE place approvals are audited — Transaction, Batch, Beneficiary, StandingOrder,
	 * ServiceRequest and account link/unlink all get identical treatment for free.
	 */
	private void auditDecision(QueuedAction action, ActionApprovalRequest request, Outcome outcome,
	                           String reason) {

		var outcomes = ApprovalAuditActions.forAction(action.getAction());
		if (outcomes == null) {
			log.error("No audit action mapped for approvable action [{}] — this approval is NOT recorded. "
					+ "Add it to ApprovalAuditActions.", action.getAction());
			return;
		}

		var auditAction = switch (outcome) {
			case APPROVED -> outcomes.approved();
			case VERIFIED -> outcomes.verified();
			case REJECTED -> outcomes.rejected();
		};

		var event = AuditEvent.builder()
				.action(auditAction)
				.result(AuditResult.SUCCESS)
				.resourceType(outcomes.resourceType())
				// A batch-ENTRY decision names the child transaction; everything else names the resource.
				.resourceId(StringUtils.hasText(request.getResourceEntryId())
						? request.getResourceEntryId() : action.getResourceId())
				.build();
		event.with("actionId", action.getId());
		event.with("reason", reason);
		auditEventPublisher.publish(event);
	}

	/** An approval attempt that was turned away — too late, forbidden, or in an unusable state. */
	private void auditRefused(QueuedAction action, ActionApprovalRequest request, String reason) {

		var outcomes = ApprovalAuditActions.forAction(action.getAction());
		if (outcomes == null) {
			return;
		}

		// Name it by what the approver was TRYING to do, so a refused rejection does not read as a
		// refused approval.
		var attempted = ApprovalStatus.REJECTED == request.getStatus()
				? outcomes.rejected() : outcomes.approved();

		auditEventPublisher.publish(AuditEvent.builder()
				.action(attempted)
				.result(AuditResult.DENIED)
				.resourceType(outcomes.resourceType())
				.resourceId(action.getResourceId())
				.failureReason(reason)
				.build());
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
