package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class StandingOrderDto extends BaseDto {

	// Schedule
	@NotNull(message = "Frequency is required")
	@Enumerated(EnumType.STRING)
	private RecurringFrequency       frequency;

	@NotNull(message = "Start date is required")
	private LocalDate                startDate;

	private LocalDate                endDate;

	// No @Max here: the ceiling is the STANDING_ORDER_MAX_OCCURRENCES setting, enforced in the service
	// against the live value — a bean-validation constant would silently cap whatever ops configure.
	@Min(value = 2, message = "Minimum 2 occurrences")
	private Integer                  totalOccurrences;

	private boolean                  requireAuthPerExecution;

	// Read-only schedule state (populated on responses)
	@Enumerated(EnumType.STRING)
	private StandingOrderStatus      status;
	private Integer                  completedOccurrences;
	private LocalDate                nextExecutionDate;
	private LocalDate                nextMonthlyDate;
	private Integer                  executionDay;
	private Integer                  currentRetryCount;
	private LocalDateTime            lastExecutedAt;

	// Transaction template
	@NotNull(message = "Transfer type is required")
	@Enumerated(EnumType.STRING)
	private ExtendedType             extendedType;

	@NotNull(message = "Amount is required")
	private BigDecimal               amount;

	// Server-derived from the validated source account (sourceAccountId).
	// Client must NOT send these on initiate — they're filled in validateSchedule.
	@Enumerated(EnumType.STRING)
	private Currency                 currency;

	private String                   sourceAccount;
	private String                   sourceAccountName;

	@NotBlank(message = "Source account is required")
	private String                   sourceAccountId;

	@NotBlank(message = "Beneficiary account is required")
	private String                   beneficiaryAccount;

	// Optional at DTO level: RTGS requires it (enforced in StandingOrderServiceImpl), INTERNAL resolves it
	// via account inquiry, and ZIPIT has none (the destination bank resolves it).
	private String                   beneficiaryName;

	private String                   beneficiaryBankName;
	private String                   beneficiaryBankId;
	private String                   beneficiaryBankSwiftCode;
	private String                   beneficiaryMsisdn;
	private String                   beneficiaryId;

	private String                   narration;
	private boolean                  beneficiaryDetailsOnStatement;
	private boolean                  imttWaived;
	private String                   imttWaiverReason;

	// Audit (read-only on responses)
	private String                   clientId;
	private String                   initiatedBy;
	private String                   initiatorName;
	private List<String>             approvedBy;
	private List<String>             rejectedBy;
	private String                   rejectedReason;
	private String                   cancelledBy;

	// Execution tracking (read-only, populated on detail view)
	private StandingOrderExecutionSummary executionSummary;
}
