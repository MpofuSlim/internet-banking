package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.StpMessageActionDto;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;

import zw.co.innbucks.online.banking.domain.dto.StpMessagesSummaryDto;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Maker-checker actions on STP messages — resubmit (outbound), repair and reprocess (inbound).
 * The message lives upstream in trustlink-integration; this service owns the LOCAL approval
 * half — the pending request, the queued action, approver notification — and instructs
 * trustlink only after a checker approves.
 */
public interface BackOfficeStpMessageActionService {

	/** Maker raises a resubmit request for an eligible outbound message. */
	ActionResponseDto requestResubmit(String swiftMessageId, String reason) throws ValidationException;

	/**
	 * Maker proposes beneficiary corrections on an eligible failed inbound credit. {@code changes}
	 * is keyed by trustlink field name; only the repair whitelist is accepted, and values equal to
	 * the message's current ones are dropped (a repair must change something — reprocess is the
	 * no-edit verb).
	 */
	ActionResponseDto requestRepair(String swiftMessageId, String reason, Map<String, String> changes)
			throws ValidationException;

	/** Maker asks for an eligible failed inbound credit to be re-settled unchanged. */
	ActionResponseDto requestReprocess(String swiftMessageId, String reason) throws ValidationException;

	/** Checker asks to decide — issues the 2FA token when the participant requires one. */
	ActionResponseDto initiateApproval(String requestId) throws ValidationException;

	/** Checker's decision; on approval the trustlink call happens here. */
	StpMessageActionRequest processApproval(ActionApprovalRequest request);

	/** Maker withdraws their own pending request (frees the pending-actions slot). */
	StpMessageActionRequest cancel(String requestId) throws ValidationException;

	/** The one in-flight request on a message, if any — drives the message page's action panel. */
	Optional<StpMessageActionRequest> getPendingForMessage(String swiftMessageId);

	/**
	 * Every request ever raised on a message, oldest first — decided ones included. The upstream
	 * timeline only records actions that were approved AND succeeded, so without this a rejected,
	 * cancelled or upstream-failed request vanishes the moment the page reloads — precisely the
	 * outcomes an investigating operator needs to see.
	 */
	List<StpMessageActionRequest> getHistoryForMessage(String swiftMessageId);

	/** Pending requests for a page of messages — the list page's row badges, one batched lookup. */
	List<StpMessageActionRequest> getPendingForMessages(Collection<String> swiftMessageIds);

	/**
	 * The whole approval queue, oldest first. Answers "what is waiting for me?" from LOCAL rows
	 * alone: the upstream search cannot filter by a local pending action, so the queue is listed
	 * from the request snapshots rather than by narrowing the messages table.
	 */
	List<StpMessageActionRequest> getPendingRequests();

	long countPending();

	/** Portal shape of a request — resolves the maker's display name for the approval panel. */
	StpMessageActionDto toDto(StpMessageActionRequest request);

	/** Work-queue tile counts for the messages page (trustlink count queries + the local pending count). */
	StpMessagesSummaryDto getSummary() throws ValidationException;

}
