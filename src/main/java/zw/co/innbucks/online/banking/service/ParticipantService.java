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

	/**
	 * True when the participant is an individual (retail) profile. Corporate-only features
	 * (batches, service requests, telegraphic transfers) call this to refuse server-side —
	 * hiding the nav is not enough, since an individual's user holds the same ROLE_CLIENT
	 * authorities as a corporate's and could POST the endpoint directly.
	 */
	boolean isIndividual(String participantId);

	/**
	 * Persists an individual profile. The only sanctioned creation path — {@link #post} refuses
	 * INDIVIDUAL so the generic back office create endpoint cannot produce a user-less, permission-less
	 * half-profile. Called only by IndividualOnboardingService, which pairs it with the single user.
	 */
	Participant createIndividual(Participant participant);
}
