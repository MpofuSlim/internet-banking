package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

import java.util.Set;

/**
 * A user's access to a profile OTHER than their home one — the whole of multi-profile access.
 *
 * The default profile stays where it has always been, on {@code users.participant_id} with its mandate in
 * {@code users.permissions}. That is deliberate: every existing single-profile user keeps working with no
 * migration and no behaviour change, because nothing about their row moves. This table only ever ADDS.
 *
 * Each link carries its OWN permission set, so the same person can be a full signatory at the parent and
 * view-only at a subsidiary. On a switch the principal's authorities are rebuilt from THIS set alone —
 * never unioned with the home mandate — which is what keeps a view-only link view-only.
 *
 * The permissions here are the same client permissions a user holds directly ({@code ROLE_CLIENT} plus the
 * {@code ROLE_CLIENT_*} values); {@code Role} is a back-office-only construct and has no place on a link.
 *
 * {@code participantId} may point at ANY active participant, corporate or individual — a business owner's
 * personal profile and their profiles can sit behind one login.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "user_profile_access",
		indexes = {
				@Index(name = "user_profile_access_user_id_index", columnList = "userId"),
				@Index(name = "user_profile_access_participant_id_index", columnList = "participantId")
		})
@Where(clause = "deleted is null")
public class UserProfileAccess extends AbstractEntity {

	private String userId;

	/** The additional profile. Any ParticipantType — never filter this to CORPORATE. */
	private String participantId;

	// EAGER mirrors User.permissions: the switch builds the principal's authorities straight off this set,
	// and approver discovery joins it, so it is always wanted whenever the link is.
	@ManyToMany(fetch = FetchType.EAGER)
	@JoinTable(name = "user_profile_access_permissions")
	private Set<Permission> permissions;

	/**
	 * Suspends access without destroying the record of who once had it. Back office reaches for this when a
	 * secondment ends; the link stays visible and reversible, and an in-flight session cannot switch into it.
	 */
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean active = true;

	/** The back office user who granted the access — belt and braces beside the audit record. */
	private String linkedBy;
}
