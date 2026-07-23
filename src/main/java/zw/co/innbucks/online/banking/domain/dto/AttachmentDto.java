package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ScanStatus;
import zw.co.innbucks.online.banking.domain.enums.TelegraphicTransferDocumentType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AttachmentDto {

	private String              id;
	private OwnerType           ownerType;
	private String              ownerId;
	private AttachmentCategory  category;
	private TelegraphicTransferDocumentType documentType;
	private String              originalFileName;
	private long                sizeBytes;
	private String              contentType;
	private ScanStatus          scanStatus;
	private UploadedRole        uploadedRole;
	private String              uploadedByName;
	private LocalDateTime       created;
}
