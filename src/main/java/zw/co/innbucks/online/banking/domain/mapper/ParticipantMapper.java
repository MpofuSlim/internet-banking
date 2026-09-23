package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingFacilityService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.List;
import java.util.Objects;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class ParticipantMapper extends BaseMapper<ParticipantDto, Participant> {

	@Autowired
	ClientAccountService accountService;

	@Autowired
	UserService userService;

	@Autowired
	InvoiceDiscountingFacilityService facilityService;

	/**
	 * The participant's own fields. The invoice-discounting fields on the DTO live on the participant's
	 * {@link InvoiceDiscountingFacility}, and are filled by {@link #mapFromDomain} / {@link #mapFromDomainList}.
	 * ⚠️ Every controller builds its DTO through this mapper — a DTO that skipped the fill would render the
	 * facility config page blank, and saving that page would switch the supplier off and clear its rates.
	 */
	@Mapping(target = "invoiceDiscountingSupplierEnabled", ignore = true)
	@Mapping(target = "invoiceDiscountingDebtorEnabled", ignore = true)
	@Mapping(target = "discountingSupplierLimit", ignore = true)
	@Mapping(target = "discountingSupplierLimitExpiry", ignore = true)
	@Mapping(target = "discountingDebtorLimit", ignore = true)
	@Mapping(target = "discountingDiscountRate", ignore = true)
	@Mapping(target = "discountingFeeRate", ignore = true)
	@Mapping(target = "bankClientId", ignore = true)
	@Mapping(target = "bankFacilityAccount", ignore = true)
	@Mapping(target = "bankLimitId", ignore = true)
	@Mapping(target = "bankLimitRefNo", ignore = true)
	protected abstract ParticipantDto toDto(Participant participant);

	@Override
	public ParticipantDto mapFromDomain(Participant participant) {

		var dto = toDto(participant);
		if (dto != null && StringUtils.hasText(participant.getId())) {
			applyFacility(dto, facilityService.getOrNew(participant.getId()));
		}
		return dto;
	}

	@Override
	public List<ParticipantDto> mapFromDomainList(List<Participant> participants) {

		if (participants == null) {
			return null;
		}
		// ONE read for the page's facilities, not one per row
		var facilities = facilityService.findAllByParticipantIdIn(participants.stream()
				.map(Participant::getId).filter(Objects::nonNull).toList());
		return participants.stream()
				.map(participant -> {
					var dto = toDto(participant);
					if (dto != null) {
						var facility = facilities.get(participant.getId());
						applyFacility(dto, facility != null ? facility
								: InvoiceDiscountingFacility.none(participant.getId()));
					}
					return dto;
				})
				.toList();
	}

	private static void applyFacility(ParticipantDto dto, InvoiceDiscountingFacility facility) {

		dto.setInvoiceDiscountingSupplierEnabled(facility.isSupplierEnabled());
		dto.setInvoiceDiscountingDebtorEnabled(facility.isDebtorEnabled());
		dto.setDiscountingSupplierLimit(facility.getSupplierLimit());
		dto.setDiscountingSupplierLimitExpiry(facility.getSupplierLimitExpiry());
		dto.setDiscountingDebtorLimit(facility.getDebtorLimit());
		dto.setDiscountingDiscountRate(facility.getDiscountRate());
		dto.setDiscountingFeeRate(facility.getFeeRate());
		dto.setBankClientId(facility.getBankClientId());
		dto.setBankFacilityAccount(facility.getBankFacilityAccount());
		dto.setBankLimitId(facility.getBankLimitId());
		dto.setBankLimitRefNo(facility.getBankLimitRefNo());
	}

	@AfterMapping
	public void afterMap(@MappingTarget Participant participant) {

		if (!StringUtils.hasText(participant.getId())) {
			participant.setActive(true);
			participant.setTwoFactorAuthEnabled(true);
			participant.setRtgsStpEnabled(true);
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget ParticipantDto participantDto) {

		participantDto.setNumberOfUsers(userService.getNumberOfUsers(participantDto.getId()));
		participantDto.setNumberOfAccounts(accountService.getNumberOfAccounts(participantDto.getId()));

	}
}
