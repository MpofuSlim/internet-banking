package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.ZimraRegistrationStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One capture of a corporate's ZIMRA registration: the TIN plus the WHOLE set of accounts that may pay its
 * domestic tax. Each save replaces what was registered before, so the row carries both the proposed set and
 * a snapshot of the set it replaces — the audit trail's "before / after" comes from here, not from
 * re-reading accounts that have since changed.
 *
 * <p>The participant's own {@code tin}/{@code taxpayerName} and the accounts' {@code zimraTaxAccount} flags
 * are written ONLY when ZIMRA answers {@code 000} to the SIGN_UP sent from the confirmation; this row is the
 * record of the attempt either way.
 */
@Getter
@Setter
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "zimra_registration_requests",
		indexes = {
				@Index(name = "idx_zimra_registration_participant", columnList = "participantId"),
				@Index(name = "idx_zimra_registration_status", columnList = "status"),
				@Index(name = "idx_zimra_registration_created", columnList = "created"),
				@Index(name = "idx_zimra_registration_participant_status", columnList = "participantId, status")
		})
@Where(clause = "deleted is null")
public class ZimraRegistrationRequest extends AbstractEntity {

	@Column(nullable = false)
	private String                  participantId;

	@Column(nullable = false)
	private String                  tin;

	/** The TIN registered when this was captured; null on a first registration. */
	private String                  previousTin;

	/** From the server-side verify at capture, overwritten by what SIGN_UP returns. */
	private String                  taxpayerName;

	// Converter-joined id lists overflow the varchar(255) default — same reason Beneficiary uses text.
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	@lombok.Builder.Default
	private List<String>            accountIds         = new ArrayList<>();

	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	@lombok.Builder.Default
	private List<String>            previousAccountIds = new ArrayList<>();

	/** Mask + currency per nominated account, for display and audit — accounts may be unlinked later. */
	@Column(columnDefinition = "text")
	private String                  accountsSummary;

	@Column(columnDefinition = "text")
	private String                  previousAccountsSummary;

	/**
	 * Back-office captures only: the accounts as the server's inquiry described them (JSON list of
	 * {@code ZimraCapturedAccountDto}). The bank's accounts become linked rows only when ZIMRA accepts the
	 * registration, so until then this is the one place that says which accounts, and whose, were asked
	 * for. Null on every client capture, which is also how the two channels are told apart afterwards.
	 */
	@Column(columnDefinition = "text")
	private String                  capturedAccounts;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ZimraRegistrationStatus status;

	private String                  initiatedBy;
	private String                  initiatorName;

	/** Set when the request leaves INITIATED, whichever way. */
	private LocalDateTime           processed;

	private String                  responseCode;
	private String                  responseDescription;
	private String                  upstreamReference;

	/**
	 * ZIMRA gave no definitive answer (the call threw, or answered its "service error" code): the change MAY
	 * have been applied on its side while our records were left as they were. Distinct from a decline, which
	 * is a definite no — the two need different words on screen.
	 */
	@lombok.Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean                 outcomeUnknown = false;
}
