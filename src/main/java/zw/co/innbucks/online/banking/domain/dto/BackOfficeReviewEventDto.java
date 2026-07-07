package zw.co.innbucks.online.banking.domain.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;
import zw.co.innbucks.core.dto.BaseDto;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewEventType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder(toBuilder = true)
@JsonIgnoreProperties(ignoreUnknown = true)
public class BackOfficeReviewEventDto extends BaseDto {

	private ReviewEventType  eventType;
	private String           actorId;
	private String           actorName;
	private ReviewActorType  actorType;
	private String           actorRole;
	private ReviewVisibility visibility;
	private String           message;
}
