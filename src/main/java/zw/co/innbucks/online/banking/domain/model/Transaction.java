package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationReviewReasonCode;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "transactions",
		indexes = {
				@Index(name = "transaction_amount_index", columnList = "amount"),
				@Index(name = "transaction_status_index", columnList = "status"),
				@Index(name = "transaction_response_code_index", columnList = "responseCode"),
				@Index(name = "transaction_client_id_index", columnList = "clientId"),
				@Index(name = "transaction_group_id_index", columnList = "groupId"),
				@Index(name = "transaction_batch_id_index", columnList = "batchId"),
				@Index(name = "transaction_standing_order_id_index", columnList = "standingOrderId"),
				@Index(name = "transaction_tran_type_index", columnList = "type"),
				@Index(name = "transaction_extended_type_index", columnList = "extendedType"),
				// RTGS review queue + dashboard counts filter on this every refresh
				@Index(name = "transaction_notification_status_index", columnList = "notificationStatus"),
				@Index(name = "transaction_deleted_index", columnList = "deleted"),
				@Index(name = "transaction_created_index", columnList = "created"),
				@Index(name = "transaction_updated_index", columnList = "updated"),
				@Index(name = "transaction_processed_index", columnList = "processed"),
				@Index(name = "transaction_debit_mode_index", columnList = "debitMode"),
				@Index(name = "transaction_source_account_index", columnList = "sourceAccount"),
				@Index(name = "transaction_imtt_waiver_reason_index", columnList = "imttWaiverReason")
				// The transaction-search columns (reference, narration, beneficiaryAccount, beneficiaryName,
				// beneficiaryBankName) are deliberately NOT btree-indexed. Search is LOWER(col) LIKE '%term%'
				// (leading wildcard) across all five in one OR'd box; a btree cannot serve a leading wildcard,
				// so those default btrees were pure write-amplification. They are replaced by pg_trgm GIN
				// indexes on LOWER(col) — a functional/opclass index JPA can't express — which DO serve the
				// LIKE and turn the whole OR into a BitmapOr of index scans. See docs/db/transaction-search-trgm.sql.
		})
@Where(clause = "deleted is null")
public class Transaction extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private TranType             type;
	private BigDecimal           amount;
	@Enumerated(EnumType.STRING)
	private TranStatus           status;
	private String               clientId;
	private String               batchId;
	// Department (Group) of the back office initiator; stamped at initiation. Null for
	// client-initiated transactions and back office staff with no department.
	private String               groupId;
	private String               standingOrderId;
	@Enumerated(EnumType.STRING)
	private Currency             currency;
	private String               reference;
	private String               debitReference;
	private String               creditReference;
	private String               upstreamReference;
	private String               narration;
	private String               initiatedBy;
	private String               initiatorName;
	private LocalDateTime        processed;
	@Enumerated(EnumType.STRING)
	private ExtendedType         extendedType;
	@Enumerated(EnumType.STRING)
	private DebitMode            debitMode;
	private String               sourceMsisdn;
	private String               sourceAccount;
	private String               sourceAccountName;
	private String               sourceAccountBranch;
	private String               beneficiaryAccountBranch;
	@Transient
	private String               sourceAccountId;
	private String               beneficiaryAccount;
	private String               beneficiaryMsisdn;
	private String               beneficiaryName;
	private String               beneficiaryBankName;
	private String               beneficiaryBankId;
	private String               beneficiaryBankSwiftCode;
	private String               beneficiaryId;
	@Transient
	private boolean              saveAsBeneficiary;
	@Transient
	private String               beneficiaryAlias;
	private String               provider;
	private String               providerProduct;
	private String               responseCode;
	// ENQUIRY count for a ZIPIT left PROCESSING. The reconciliation poller increments it every cycle and
	// stops polling a row once it reaches serviceConfig.zipitReconciliationMaxAttempts — zimswitch answers
	// 009 ("still processing") forever for a DEBIT_FAILED row, and the poller query is oldest-first with a
	// page limit, so without a cap an unresolvable row sits at the head of the queue and starves newer sends.
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("0")
	private int                  reconciliationAttempts        = 0;
	private String               debitResponseCode;
	private String               creditResponseCode;
	private boolean              debitReversed;
	private boolean              creditReversed;
	private String               responseDescription;
	private String               creditResponseDescription;
	private String               debitResponseDescription;
	@Enumerated(EnumType.STRING)
	private NotificationStatus   notificationStatus;
	private String               notificationReference;
	private String               notificationResponseDescription;
	@Enumerated(EnumType.STRING)
	private NotificationReviewReasonCode notificationReviewReasonCode;
	private String               notificationReviewedBy;
	private LocalDateTime        notificationReviewedAt;
	@Column(columnDefinition = "TEXT")
	private String               notificationReviewReason;
	// text, not the varchar(255) default — converter-joined lists overflow 255 chars (see ServiceRequest)
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>         approvedBy                    = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>         rejectedBy                    = new ArrayList<>();
	private String               rejectedReason;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean              imttWaived                    = false;
	private String               imttWaiverReason;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean              beneficiaryDetailsOnStatement = false;
	@OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
	private List<SafTransaction> safTransactions;

	// TELEGRAPHIC only: the one-to-one TT form data, saved via its own repository at initiation
	// and loaded on demand through TransactionService.withTelegraphicTransferDetails on detail
	// paths (details views, PDFs, emails, CSV report). Deliberately NOT a JPA association: an
	// optional inverse one-to-one cannot be lazy, so mapping it cost an extra query per row on
	// every transaction list for the overwhelming majority of rows that are not TT.
	@Transient
	private TelegraphicTransferRequest            telegraphicTransferRequest;

	// TELEGRAPHIC only: upload-first attachment sessions the initiate path binds to this
	// transaction atomically (same F1 pattern as invoice discounting).
	@Transient
	private List<String>         attachmentSessionIds;

	// Optimistic locking — concurrent status writes (user cancel vs scheduled job, double
	// submits) fail fast instead of silently last-write-winning. Mirrors QueuedAction.
	// Pre-existing rows need the version backfill in docs/db/transaction-optimistic-lock.sql.
	@Version
	private Long                 version;
}
