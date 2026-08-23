package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.RequestType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.util.StringListConverter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "service_requests",
		indexes = {
				@Index(name = "service_requests_client_id_index", columnList = "clientId"),
				@Index(name = "service_requests_status_index", columnList = "status"),
				@Index(name = "service_requests_created_index", columnList = "created"),
				@Index(name = "service_requests_updated_index", columnList = "updated"),
				@Index(name = "service_requests_deleted_index", columnList = "deleted"),
				@Index(name = "service_requests_batch_id_index", columnList = "batchId")
		})
@Where(clause = "deleted is null")
public class ServiceRequest extends AbstractEntity {

	private String       clientId;
	private String       batchId;
	@Enumerated(EnumType.STRING)
	private RequestType  type;
	@Enumerated(EnumType.STRING)
	private TranStatus   status;
	private String       sourceAccount;
	private String       feeAccount;
	private String       narration;
	@Column(nullable = false)
	private BigDecimal   amount;
	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private Currency     currency;
	private String       details;
	private String       reference;
	private String       initiatedBy;
	private String       initiatorName;
	// text, not the varchar(255) default: these converter-joined lists grow with the approver
	// count / notification list and 255 chars has been overflowed in production (10 emails).
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> approvedBy         = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> rejectedBy         = new ArrayList<>();
	@Column(columnDefinition = "text")
	@Convert(converter = StringListConverter.class)
	private List<String> notificationEmails = new ArrayList<>();
	private String       rejectedReason;
	private String       responseCode;
	private String       responseDescription;
}
