package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;

import java.time.LocalDateTime;
import java.util.Set;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "users",
		indexes = {
				@Index(name = "user_email_index", columnList = "email"),
				@Index(name = "user_msisdn_index", columnList = "msisdn"),
				@Index(name = "user_participant_id_index", columnList = "participantId"),
				@Index(name = "user_group_id_index", columnList = "groupId")
		})
@Where(clause = "deleted is null")
public class User extends AbstractEntity {

	private String          firstName;
	private String          lastName;
	private String          email;
	private String          msisdn;
	private boolean         active;
	private String          participantId;
	// Department (Group) the user belongs to; null for non-back-office users and for
	// cross-department staff (admin, system support) who bypass department segregation.
	private String          groupId;
	@OneToOne(fetch = FetchType.EAGER, cascade = CascadeType.ALL)
	@JoinColumn(name = "credentialId", referencedColumnName = "id")
	private Credential      credential;
	@ManyToMany(fetch = FetchType.EAGER)
	@JoinTable(name = "user_permissions")
	private Set<Permission> permissions;
	// EAGER: login builds authorities from roles; back office user counts stay
	// small enough that the extra join on user list queries is acceptable
	@ManyToMany(fetch = FetchType.EAGER)
	@JoinTable(name = "user_roles")
	private Set<Role>       roles;
	@Transient
	private Set<String>     userPermissions;
	// Incoming role ids from the admin user form; resolved to Role rows on save
	@Transient
	private Set<String>     userRoles;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean         termsAccepted        = false;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean         twoFactorAuthEnabled = false;
	private LocalDateTime   termsAcceptedDate;
	@Enumerated(EnumType.STRING)
	private TokenDeliveryChannel preferedTokenDeliveryChannel = TokenDeliveryChannel.EMAIL;

}
