package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AttachmentSessionRequest {

	@NotNull(message = "Owner type is required")
	private OwnerType            ownerType;

	private String               ownerId;

	@NotNull(message = "Category is required")
	private AttachmentCategory   category;

	@NotBlank(message = "Original file name is required")
	@Size(max = 255)
	private String               originalFileName;

	@NotBlank(message = "Declared content type is required")
	@Size(max = 100)
	private String               declaredContentType;

	@Positive(message = "Total size must be greater than zero")
	private long                 totalSizeBytes;
}
