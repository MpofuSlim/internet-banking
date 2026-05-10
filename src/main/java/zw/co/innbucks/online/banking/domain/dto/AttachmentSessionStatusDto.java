package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.UploadSessionStatus;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AttachmentSessionStatusDto {

	private String                sessionId;
	private List<Integer>         receivedChunks;
	private int                   totalChunks;
	private LocalDateTime         expiresAt;
	private UploadSessionStatus   status;
}
