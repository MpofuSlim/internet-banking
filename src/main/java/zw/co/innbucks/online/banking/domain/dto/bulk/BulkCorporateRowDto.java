package zw.co.innbucks.online.banking.domain.dto.bulk;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import zw.co.innbucks.online.banking.domain.enums.AuthType;

import java.util.List;

/**
 * One corporate from an uploaded file: what the single "create a corporate" call takes, plus the
 * accounts to link. The rules are those of {@code UpdateClientDetailsDto}, the corporate details form.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BulkCorporateRowDto {

	/** The row's number in the file as a spreadsheet shows it (the header is row 1). */
	private int row;

	@NotBlank(message = "Company name is required")
	@Size(max = 255, message = "Company name must not exceed 255 characters")
	private String name;

	@NotBlank(message = "Email is required")
	@Email(message = "Invalid email format")
	private String email;

	@NotNull(message = "Sign-off type is required (SIMPLE, BASIC, EXTENDED or TIERED)")
	private AuthType authType;

	private List<BulkAccountDto> accounts;
}
