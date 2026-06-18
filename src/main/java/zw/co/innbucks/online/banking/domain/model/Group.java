package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

/**
 * A team a back office user belongs to (Retail, Operations, Finance, …). Surfaced to ops as
 * "departments"; the entity stays the generic {@code Group} tied to a participant so the same
 * model can later scope client-side groups without a rename — the back office participant owns
 * the department rows, a corporate participant would own its own groups.
 *
 * Identified by name (unique per participant, renameable) — like {@link Role}. Other entities
 * reference a department by its UUID, never by name, so a rename is safe.
 *
 * Approval segregation matches an action's initiator group to the approver's group, layered on
 * top of the granular back office permission check (a permission says <em>whether</em> you may
 * approve; the group says <em>whose</em> work). Cross-department staff (admin, system support)
 * carry no group and bypass the match.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "participant_groups",
		indexes = {
				@Index(name = "group_participant_id_index", columnList = "participantId")
		})
@Where(clause = "deleted is null")
public class Group extends AbstractEntity {

	@Column(nullable = false)
	private String name;            // "Retail", "Operations", "Finance" — unique per participant

	@Column(nullable = false)
	private String participantId;   // owning participant (back office today)

	private String description;

	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean active = true;
}
