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
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Entity
@SuperBuilder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "beneficiaries",
		indexes = {
				@Index(name = "idx_beneficiary_client_id", columnList = "clientId"),
				@Index(name = "idx_beneficiary_account_number", columnList = "accountNumber"),
				@Index(name = "idx_beneficiary_status", columnList = "status"),
				@Index(name = "idx_beneficiary_type", columnList = "type"),
				@Index(name = "idx_beneficiary_created", columnList = "created"),
				@Index(name = "idx_beneficiary_deleted", columnList = "deleted"),
				@Index(name = "idx_beneficiary_client_status", columnList = "clientId, status"),
				@Index(name = "idx_beneficiary_client_status_type", columnList = "clientId, status, type")
		})
@Where(clause = "deleted is null")
public class Beneficiary extends AbstractEntity {

	private String               clientId;

	@Column(nullable = false)
	private String               name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BeneficiaryType      type;

	@Column(nullable = false)
	private String               accountNumber;

	// Nullable: ZIPIT beneficiaries carry no account-holder name (the destination bank resolves it).
	// RTGS/INTERNAL still require it — enforced in BeneficiaryServiceImpl.validateBeneficiaryFields.
	@Column
	private String               accountName;

	@Enumerated(EnumType.STRING)
	private Currency             currency;

	// RTGS-specific fields (null for INTERNAL_TRANSFER)
	private String               bankId;
	private String               bankName;
	private String               swiftCode;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private BeneficiaryStatus    status;

	private String               responseCode;
	private String               responseDescription;

	// Audit - initiator
	private String               initiatedBy;
	private String               initiatorName;

	// Audit - approvers/rejectors
	// text, not the varchar(255) default — converter-joined lists overflow 255 chars (see ServiceRequest)
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>         approvedBy    = new ArrayList<>();

	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>         rejectedBy    = new ArrayList<>();

	private String               rejectedReason;

	// Usage tracking
	private LocalDateTime        lastUsed;

	@Column(nullable = false)
	private Integer              usageCount    = 0;
}
