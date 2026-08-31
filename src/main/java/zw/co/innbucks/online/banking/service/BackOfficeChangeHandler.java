package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;

/**
 * What to actually do once a checker has approved one captured change. Every implementation calls
 * the SAME service method the back office screen used to call directly — the only thing this gate
 * changes is WHEN that call happens, so no business rule, validation or audit record is duplicated
 * or bypassed here.
 *
 * <p>Spring collects every bean implementing this into the registry, so a future dual-controlled
 * back office operation is one enum value plus one bean — nothing in the approval flow changes.
 */
public interface BackOfficeChangeHandler {

	BackOfficeOperation operation();

	/**
	 * Refuse an impossible request on the MAKER's screen rather than after a checker has approved it.
	 * Runs at capture time, before anything is persisted.
	 */
	default void validate(BackOfficeChangeRequest request) throws ValidationException {

	}

	/**
	 * The target's current state as JSON, or null for operations that create something new (there is
	 * nothing to have changed underneath them).
	 *
	 * <p>Called TWICE by the service — once at capture, to store the "before" side of the checker's
	 * diff, and again at approval, to prove the target has not moved since. Keeping the comparison in
	 * the service rather than in each handler means no handler can forget to make it and quietly
	 * overwrite a change somebody else made while the request sat in the queue.
	 */
	default String snapshot(BackOfficeChangeRequest request) throws ValidationException {

		return null;
	}

	/**
	 * Applies the change. Returns the id of the entity created or affected, for the trail from
	 * request to real record; null when the operation has no such id (a deletion, say).
	 */
	String execute(BackOfficeChangeRequest request) throws ValidationException;
}
