package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.RecurringPaymentStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "recurring_payments",
		indexes = {
				@Index(name = "recurring_payment_client_status_index", columnList = "clientId, status"),
				@Index(name = "recurring_payment_status_next_execution_index", columnList = "status, nextExecutionDate"),
				@Index(name = "recurring_payment_beneficiary_account_index", columnList = "beneficiaryAccount"),
				@Index(name = "recurring_payment_created_index", columnList = "created"),
				@Index(name = "recurring_payment_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class RecurringPayment extends AbstractEntity {

	@Column(nullable = false)
	private String                clientId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private RecurringFrequency    frequency;

	@Column(nullable = false)
	private LocalDate             startDate;

	private LocalDate             endDate;
	private Integer               totalOccurrences;

	@Column(nullable = false)
	private Integer               completedOccurrences = 0;

	private LocalDate             nextExecutionDate;
	private LocalDate             nextMonthlyDate;
	private Integer               executionDay;

	@Column(nullable = false)
	private boolean               requireAuthPerExecution;

	@Column(nullable = false)
	private Integer               currentRetryCount    = 0;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private RecurringPaymentStatus status;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ExtendedType          extendedType;

	@Column(nullable = false)
	private BigDecimal            amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Currency              currency;

	@Column(nullable = false)
	private String                sourceAccount;

	private String                sourceAccountName;
	private String                sourceAccountId;

	@Column(nullable = false)
	private String                beneficiaryAccount;

	@Column(nullable = false)
	private String                beneficiaryName;

	private String                beneficiaryBankName;
	private String                beneficiaryBankId;
	private String                beneficiaryBankSwiftCode;
	private String                beneficiaryMsisdn;
	private String                beneficiaryId;

	private String                narration;

	@Column(nullable = false)
	private boolean               beneficiaryDetailsOnStatement = false;

	@Column(nullable = false)
	private boolean               imttWaived                    = false;

	private String                imttWaiverReason;

	@Column(nullable = false)
	private String                initiatedBy;

	@Column(nullable = false)
	private String                initiatorName;

	@Convert(converter = StringListConverter.class)
	private List<String>          approvedBy           = new ArrayList<>();

	@Convert(converter = StringListConverter.class)
	private List<String>          rejectedBy           = new ArrayList<>();

	private String                rejectedReason;
	private String                cancelledBy;

	private LocalDateTime         lastExecutedAt;

	@Column(nullable = false)
	private Integer               consecutiveFailures  = 0;
}
