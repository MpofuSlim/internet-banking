package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateInvoiceDiscountingDto;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.List;

public interface ParticipantService extends JpaCrudService<Participant> {

	Participant findByIdAndValidate(String participantId) throws ValidationException;


	long countParticipantsByType(ParticipantType participantType);

	Participant changeActiveStatus(String participantId, boolean isActive);

	List<Participant> getParticipants();

	List<Participant> getParticipantsByType(ParticipantType type);

	Page<Participant> getParticipantsByType(ParticipantType type, Pageable pageable);

	Page<Participant> getParticipantsByTypeAndName(ParticipantType type, String name, Pageable pageable);

	Participant updateClientDetails(String clientId, UpdateClientDetailsDto request);

	Participant updateInvoiceDiscountingConfig(String clientId, UpdateInvoiceDiscountingDto request);

	List<Participant> getEnabledDebtors();

	List<Participant> getEnabledDebtorsForClient(String currentClientId);

	List<Participant> getEnabledSuppliers();

	Page<Participant> getEnabledSuppliers(String search, Pageable pageable);

	Page<Participant> getEnabledDebtors(String search, Pageable pageable);
}
