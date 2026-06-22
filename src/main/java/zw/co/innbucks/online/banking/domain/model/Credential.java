package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "credentials",
		indexes = {
				// Username uniqueness is currently enforced ONLY by an application check-then-act
				// (case-insensitive) — there is NO database unique constraint and no schema.sql.
				// A partial unique index on lower(username) WHERE deleted IS NULL would close the
				// check-then-act TOCTOU and free a soft-deleted row's username, but the live data has
				// many case-variant duplicate username groups, so it needs a data-cleanup decision
				// first. Do not add `unique = true` here — JPA cannot express a partial unique index.
				@Index(name = "credentials_username_index", columnList = "username"),
				@Index(name = "credentials_active_index", columnList = "active")
		})
@Where(clause = "deleted is null")
public class Credential extends AbstractEntity {

	private boolean       active;
	private boolean       locked;
	private int           loginAttempts;
	private String        username;
	private LocalDateTime lastLogin;
	private String        password;
	@OneToOne(mappedBy = "credential", cascade = CascadeType.ALL)
	private User          user;
}
