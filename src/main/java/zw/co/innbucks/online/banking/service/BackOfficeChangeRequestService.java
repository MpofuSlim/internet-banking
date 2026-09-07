package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeChangeRequestDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;

import java.time.LocalDate;
import java.util.List;

/**
 * Dual control over back office changes to a client: the maker captures, a second officer decides,
 * and only then does anything actually happen to the client's record.
 */
public interface BackOfficeChangeRequestService {

	/**
	 * Whether captures must go through approval. False puts the back office screens straight back on
	 * their previous behaviour, where the maker's call applies immediately.
	 *
	 * <p>Read SERVER-side by every capture endpoint, never by the browser: a switch the front end
	 * decided would be one an edited request could talk its way past.
	 */
	boolean isEnabled();

	/**
	 * Captures one change for approval. Nothing is applied and no notification reaches the client —
	 * the payload simply waits.
	 *
	 * @param clientId    the participant being changed; null for an operation that creates one
	 * @param targetId    the record being changed; null for an operation that creates one
	 * @param displayName what the queue should call this request
	 * @param payload     the DTO the maker submitted, serialised as-is
	 */
	ActionResponseDto submit(BackOfficeOperation operation, String clientId, String targetId,
	                         String displayName, Object payload) throws ValidationException;

	/** Issues the checker's verification code for a pending request. */
	ActionResponseDto initiateApproval(String requestId) throws ValidationException;

	/** Records the checker's decision and, on approval, runs the operation's handler. */
	BackOfficeChangeRequest processApproval(ActionApprovalRequest request);

	/** The maker withdrawing their own request before anyone has decided it. */
	BackOfficeChangeRequest cancel(String requestId) throws ValidationException;

	/**
	 * The checker queue, department-scoped to what approval will actually honour.
	 *
	 * <p>Every filter is optional and they compose: ops uses this screen to FIND a change ("what did
	 * Fari capture for Acme last Tuesday, and why was it refused?"), not only to work the open queue.
	 *
	 * @param clientId narrows to one client; null or blank means every client. Set when the officer
	 *                 arrives from a client's own page, so the list they land on is the list the badge
	 *                 they clicked was counting.
	 * @param search   case-insensitive contains across the client, the queue label, the maker, the
	 *                 approvers/rejecters and the words written about a decision. Never the ids, and
	 *                 never the payload — that is masked before anybody reads it.
	 * @param from     inclusive lower bound on the CAPTURE date; null for no lower bound.
	 * @param to       inclusive upper bound on the capture DAY — the whole of that day counts.
	 */
	Page<BackOfficeChangeRequest> getQueue(BackOfficeChangeRequestStatus status, String clientId,
	                                       String search, LocalDate from, LocalDate to, Pageable pageable);

	/** Counts exactly what {@link #getQueue} lists at PENDING_AUTHORIZATION. */
	long countPending();

	/**
	 * Changes a checker approved that then could not be applied — the client's record still reads the
	 * old way and nobody is being asked for anything.
	 *
	 * <p>Counts only the recent ones: FAILED is terminal, so an all-time tally would only ever climb.
	 * Every surface showing this number must state the window.
	 *
	 * <p>Deliberately NOT department-scoped, unlike {@link #countPending()}. See the implementation
	 * for why.
	 */
	long countFailed();

	/**
	 * Everything outstanding against one client — waiting for a checker, or approved and not applied
	 * within the same window {@link #countFailed()} counts over. Newest first. Masked exactly as the
	 * queue is, because it is read by everyone who may open the client's page rather than only by the
	 * officers who may decide it.
	 */
	List<BackOfficeChangeRequestDto> getOpenAndFailedForClient(String clientId);

	BackOfficeChangeRequest getRequest(String requestId) throws ValidationException;

	BackOfficeChangeRequestDto toDto(BackOfficeChangeRequest request);

	/**
	 * One page of requests as DTOs. Exists so the maker NAMES are resolved in a single lookup for the
	 * whole page rather than one query per row — the queue is the busiest read in this subsystem and
	 * the per-row lookup is not cached.
	 */
	List<BackOfficeChangeRequestDto> toDtos(List<BackOfficeChangeRequest> requests);
}
