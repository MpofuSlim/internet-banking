package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewEventDto;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReviewEvent;

import java.util.List;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class BackOfficeReviewMapper extends BaseMapper<BackOfficeReviewDto, BackOfficeReview> {

	@Override
	public abstract BackOfficeReviewDto mapFromDomain(BackOfficeReview review);

	// Reviews are created exclusively by openReview(); DTO→entity exists only to satisfy
	// BaseMapper. Events are ignored — the event trail is append-only via the service.
	@Mapping(target = "reviewEvents", ignore = true)
	@Override
	public abstract BackOfficeReview mapToDomain(BackOfficeReviewDto dto);

	public abstract BackOfficeReviewEventDto mapEvent(BackOfficeReviewEvent event);

	public abstract List<BackOfficeReviewEventDto> mapEvents(List<BackOfficeReviewEvent> events);
}
