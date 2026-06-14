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
				// Username uniqueness is enforced by a partial unique index in the DB
				// (WHERE deleted IS NULL) so soft-deleted credentials free up the username.
				// Do not add unique = true here — JPA cannot express a partial unique index.
				// See docs/db/invoice-discounting-constraints.sql for the DDL and deployment notes.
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
