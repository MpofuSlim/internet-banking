package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.UserProfileAccess;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserProfileAccessRepository extends JpaCrudRepository<UserProfileAccess> {

	/** Every live link for a user, active or suspended — the back office Profile Access card. */
	List<UserProfileAccess> findAllByUserId(String userId);

	/** Only the profiles the user can actually switch into right now — the switcher and My Profiles. */
	List<UserProfileAccess> findAllByUserIdAndActiveTrue(String userId);

	/** Who else can act at this profile — the back office corporate users list. */
	List<UserProfileAccess> findAllByParticipantIdAndActiveTrue(String participantId);

	/**
	 * Does this user have anywhere to switch TO? Rendered on every client page (the switcher and the
	 * "My Profiles" nav item), so it is a count and not a fetch — the overwhelmingly common answer is zero.
	 */
	long countAllByUserIdAndActiveTrue(String userId);

	/**
	 * The live link for a (user, profile) pair, whether active or suspended. Uniqueness is enforced by the
	 * service and backstopped by a partial unique index (docs/db/multi-profile-access.sql), so "first" is
	 * "only". A suspended link still counts as existing — re-linking must reactivate it, not duplicate it.
	 */
	Optional<UserProfileAccess> findFirstByUserIdAndParticipantId(String userId, String participantId);
}
