package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClientFeatureSettingRepository extends JpaCrudRepository<ClientFeatureSetting> {

	/** The type rules — the matrix back office edits. */
	List<ClientFeatureSetting> findAllByParticipantIdIsNull();

	List<ClientFeatureSetting> findAllByParticipantTypeAndParticipantIdIsNull(ParticipantType participantType);

	Optional<ClientFeatureSetting> findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
			ClientFeature feature, ParticipantType participantType);

	/** The single-client exceptions for one client. */
	List<ClientFeatureSetting> findAllByParticipantId(String participantId);

	Optional<ClientFeatureSetting> findFirstByFeatureAndParticipantId(ClientFeature feature, String participantId);
}
