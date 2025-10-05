package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "queued_actions",
		indexes = {
				@Index(name = "queued_action_status_index", columnList = "status"),
				@Index(name = "queued_action_action_index", columnList = "action"),
		})
@Where(clause = "deleted is null")
public class QueuedAction extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private Action                  action;
	@Enumerated(EnumType.STRING)
	private ActionStatus            status;
	private String                  createdBy;
	private String                  clientId;
	private String                  resourceId;
	@Transient
	private boolean                 isResourceEntry;
	@Enumerated(EnumType.STRING)
	private AuthType                authType;
	@Column(nullable = false)
	private boolean twoFactorAuthEnabled = true;
	@JoinColumn(name = "actionId")
	@OneToMany(cascade = CascadeType.ALL, fetch = FetchType.EAGER)
	private List<QueuedActionEvent> actionEvents = new ArrayList<>();

}
