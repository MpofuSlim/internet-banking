package zw.co.innbucks.online.banking.repository;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClientFeatureSettingRepository extends JpaCrudRepository<ClientFeatureSetting> {

	/**
	 * Hard-deletes every row for a feature that is no longer a {@link ClientFeature} constant (e.g. after a
	 * feature is split or renamed). Native and by string on purpose: the enum type can no longer map the
	 * stored value, so loading the entity to soft-delete it would throw. Only the one-time migration should
	 * call this.
	 */
	@Modifying
	@Query(value = "DELETE FROM client_feature_settings WHERE feature = :feature", nativeQuery = true)
	int deleteByFeatureName(@Param("feature") String feature);

	/** The type rules — the matrix back office edits. */
	List<ClientFeatureSetting> findAllByParticipantIdIsNull();

	List<ClientFeatureSetting> findAllByParticipantTypeAndParticipantIdIsNull(ParticipantType participantType);

	Optional<ClientFeatureSetting> findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(
			ClientFeature feature, ParticipantType participantType);

	/** The single-client exceptions for one client. */
	List<ClientFeatureSetting> findAllByParticipantId(String participantId);

	Optional<ClientFeatureSetting> findFirstByFeatureAndParticipantId(ClientFeature feature, String participantId);
}
