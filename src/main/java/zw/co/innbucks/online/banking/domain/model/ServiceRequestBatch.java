package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.dto.CashInstructionCsvLine;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.util.ArrayList;
import java.util.List;

/**
 * Parent of a Batch Cash Requests upload. Wraps many child {@link ServiceRequest} rows (each
 * {@code RequestType.CASH_INSTRUCTION}) under ONE {@code QueuedAction(Action.SERVICE_REQUEST_BATCH)},
 * so the whole batch takes a single approval and produces a single consolidated notification to the
 * Cash Management team. Modelled on {@link Batch}; deliberately simpler — cash instructions have no
 * core-banking debit, so there is no debit/bulk-debit/validation-mode machinery.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "service_request_batches",
		indexes = {
				@Index(name = "service_request_batches_client_id_index", columnList = "clientId"),
				@Index(name = "service_request_batches_group_id_index", columnList = "groupId"),
				@Index(name = "service_request_batches_status_index", columnList = "status"),
				@Index(name = "service_request_batches_created_index", columnList = "created"),
				@Index(name = "service_request_batches_updated_index", columnList = "updated"),
				@Index(name = "service_request_batches_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class ServiceRequestBatch extends AbstractEntity {

	private String                       clientId;
	private String                       groupId;
	private String                       reference;
	private String                       sourceAccount;
	private String                       sourceAccountName;
	private String                       feeAccount;
	@Enumerated(EnumType.STRING)
	private Currency                     currency;
	@Enumerated(EnumType.STRING)
	private TranStatus                   status;
	private String                       initiatedBy;
	private String                       initiatorName;
	// text, not the varchar(255) default — converter-joined lists overflow 255 chars (see ServiceRequest)
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>                 notificationEmails = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>                 approvedBy         = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>                 rejectedBy         = new ArrayList<>();
	private String                       rejectedReason;
	private String                       responseCode;
	private String                       responseDescription;
	private String                       fileName;
	@Transient
	private List<CashInstructionCsvLine> entries;
}
