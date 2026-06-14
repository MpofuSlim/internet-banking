package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

import java.util.HashSet;
import java.util.Set;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "approval_tiers",
		indexes = {
				@Index(name = "at_participant_id_index", columnList = "participantId"),
				@Index(name = "at_tier_level_index", columnList = "tierLevel"),
				@Index(name = "at_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class ApprovalTier extends AbstractEntity {

	@Column(nullable = false)
	private String                  participantId;

	@Column(nullable = false)
	private String                  name;

	// 1-based, sequential per participant. Validation enforces no gaps and max 5.
	@Column(nullable = false)
	private int                     tierLevel;

	@Column(nullable = false)
	private int                     requiredApprovals;

	// Users authorised to approve at this level. Validation enforces one level per user
	// (authority-threshold model) — promote by moving the user to the higher level.
	@ManyToMany(fetch = FetchType.LAZY)
	@JoinTable(
			name = "approval_tier_members",
			joinColumns = @JoinColumn(name = "approval_tier_id"),
			inverseJoinColumns = @JoinColumn(name = "user_id")
	)
	private Set<User>               members = new HashSet<>();

	// EAGER because every tier lookup needs all currency limits to determine routing.
	// orphanRemoval lets saveTiers() replacement drop currency entries cleanly.
	// MUST be a Set: the repository EntityGraph joins members + limits in one query,
	// and a List (bag) keeps the cartesian rows — each limit then appears once per member.
	@OneToMany(mappedBy = "approvalTier",
			cascade = CascadeType.ALL,
			orphanRemoval = true,
			fetch = FetchType.EAGER)
	private Set<ApprovalTierLimit>  limits = new HashSet<>();

}
