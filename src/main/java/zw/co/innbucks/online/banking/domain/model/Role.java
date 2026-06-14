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
 * A named bundle of back office permissions, assignable to users at runtime.
 * Seeded roles carry systemRole = true: their names are locked (migration and
 * support procedures reference them) but their permission sets stay editable.
 *
 * Name uniqueness is enforced in RoleService among non-deleted rows — a DB
 * UNIQUE would permanently block re-using a soft-deleted role's name.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "roles",
		indexes = {
				@Index(name = "role_name_index", columnList = "name")
		})
@Where(clause = "deleted is null")
public class Role extends AbstractEntity {

	@Column(nullable = false)
	private String name;

	private String description;

	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean systemRole;

	// EAGER: authorities are built from roles at login; a role's permission
	// set is small (bounded by the SystemPermission catalog)
	@ManyToMany(fetch = FetchType.EAGER)
	@JoinTable(name = "role_permissions")
	private Set<Permission> permissions;
}
