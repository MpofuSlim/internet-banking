package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.ClientFeatureMatrixDto;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureOverrideDto;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.List;
import java.util.Map;

/**
 * Resolves which client-facing features a client may use. The ONE source of truth for both halves of
 * a gate: the nav hides what this says is off, and the service entry point refuses it. Hiding alone is
 * never security — an individual's user holds the same ROLE_CLIENT authorities as a corporate's.
 *
 * <p>Resolution: a client-specific exception wins; otherwise the client type's rule; a missing row is
 * OFF. Reads live from the database, so a back office toggle takes effect without a restart.
 */
public interface ClientFeatureService {

	boolean isEnabled(ClientFeature feature, Participant participant);

	/** Convenience for callers holding only an id; resolves to false when the client is unknown. */
	boolean isEnabled(ClientFeature feature, String participantId);

	/**
	 * The logged-in client's own resolution. For the view guards: hiding a nav link does not stop anyone
	 * typing the URL, and a withdrawn feature whose page still renders lets a client fill in a whole form
	 * only to have it refused on submit.
	 */
	boolean isEnabledForCurrentClient(ClientFeature feature);

	/** Every feature resolved for one client — one pass, for the per-request template model. */
	Map<ClientFeature, Boolean> resolveAll(Participant participant);

	/** The type-level matrix back office edits. */
	List<ClientFeatureMatrixDto> getMatrix();

	List<ClientFeatureMatrixDto> updateMatrix(List<ClientFeatureMatrixDto> matrix);

	/** The overridable features as they stand for one client, with its recorded exceptions. */
	List<ClientFeatureOverrideDto> getClientOverrides(String participantId);

	/**
	 * Records or clears a single-client exception. A null {@code enabled} clears it, returning the
	 * client to its type's rule.
	 */
	List<ClientFeatureOverrideDto> setClientOverride(String participantId, ClientFeature feature, Boolean enabled);

	/**
	 * Inserts any missing feature × type cell with the feature's declared seed default. Runs on boot:
	 * resolution treats a missing row as OFF, so this is what stops a fresh or newly-upgraded database
	 * from silently switching live corporate features off.
	 */
	void seedMissingCells();

	/**
	 * One-time migration bridging the retired SystemSetting feature flags onto the matrix. Deletes the dead
	 * SystemSetting rows (ZIPIT_ENABLED, TELEGRAPHIC_TRANSFER_ENABLED, MULTI_PROFILE_ACCESS_ENABLED) and the
	 * orphaned UTILITY_PAYMENTS matrix rows left when that feature was split into airtime + ZIMRA. Idempotent
	 * — a no-op once the rows are gone. Runs on boot AFTER seedMissingCells so the new cells already exist.
	 */
	void retireLegacyFeatureFlags();
}
