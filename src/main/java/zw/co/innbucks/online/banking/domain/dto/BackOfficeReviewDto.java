package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class BackOfficeReviewDto extends BaseDto {

	private ReviewResourceType             resourceType;
	private String                         resourceId;
	private String                         participantId;
	private String                         participantName;
	private String                         reference;
	private BackOfficeReviewStatus         status;
	private List<BackOfficeReviewEventDto> reviewEvents;
}
