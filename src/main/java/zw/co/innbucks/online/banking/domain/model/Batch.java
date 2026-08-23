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
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.dto.RtgsCsvLine;
import zw.co.innbucks.online.banking.domain.dto.TransferCsvLive;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.BatchEntryValidationMode;
import zw.co.innbucks.online.banking.domain.enums.BatchType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "batches",
		indexes = {
				@Index(name = "batches_client_id_index", columnList = "clientId"),
				@Index(name = "batches_group_id_index", columnList = "groupId"),
				@Index(name = "batches_status_index", columnList = "status"),
				@Index(name = "batches_created_index", columnList = "created"),
				@Index(name = "batches_updated_index", columnList = "updated"),
				@Index(name = "batches_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class Batch extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private Currency                 currency;
	private String                   clientId;
	private String                   groupId;
	private String                   initiatedBy;
	private String                   initiatorName;
	private String                   reference;
	private String                   debitReference;
	private String                   upstreamReference;
	@Enumerated(EnumType.STRING)
	private TranStatus               status;
	@Enumerated(EnumType.STRING)
	private BatchType                type;
	@Enumerated(EnumType.STRING)
	private DebitMode                debitMode;
	@Enumerated(EnumType.STRING)
	private BatchEntryValidationMode entryValidationMode;
	@Transient
	private List<TransferCsvLive>    internalTransferEntries;
	@Transient
	private List<RtgsCsvLine>        rtgsTransferEntries;
	private String                   sourceAccount;
	private String                   sourceAccountName;
	private String                   sourceAccountBranch;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean                  multiSourceAccount            = false;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean                  imttWaived                    = false;
	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean                  beneficiaryDetailsOnStatement = false;
	private String                   imttWaiverReason;
	// text, not the varchar(255) default — converter-joined lists overflow 255 chars (see ServiceRequest)
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>             approvedBy                    = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String>             rejectedBy                    = new ArrayList<>();
	private String                   rejectedReason;
	private String                   responseCode;
	private String                   responseDescription;
	private String                   fileName;
}
