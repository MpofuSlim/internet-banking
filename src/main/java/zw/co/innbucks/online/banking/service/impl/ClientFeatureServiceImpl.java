package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureMatrixDto;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureOverrideDto;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ClientFeatureSettingRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
// rollbackOn = Exception: core's ValidationException is CHECKED and jakarta rolls back only on unchecked
// ones. updateMatrix writes row by row, so without this a bad row later in the list would leave the
// earlier toggles committed while the caller is told the save failed — features silently switched.
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class ClientFeatureServiceImpl implements ClientFeatureService {

	private final ClientFeatureSettingRepository repository;
	// Repository, not ParticipantService: ParticipantServiceImpl is already a dependency of UserService,
	// and going through the service here would risk closing another constructor cycle. A type lookup is
	// all this needs.
	private final ParticipantRepository          participantRepository;

	@Override
	public boolean isEnabled(ClientFeature feature, Participant participant) {

		if (participant == null) {
			return false;
		}

		// The matrix governs CLIENTS. Back office staff share several of these service entry points
		// (e.g. BackOfficeBatchApiController posts the same processBatchUpload as a corporate), and their
		// participant is BACK_OFFICE — a type the matrix holds no cell for. Resolving that through the
		// normal path would hit "missing row = OFF" and refuse counter-initiated work outright, with no
		// toggle able to restore it. Back office is gated by its own BATCH_INITIATE-style permissions.
		if (ParticipantType.BACK_OFFICE == participant.getParticipantType()) {
			return true;
		}

		return repository.findFirstByFeatureAndParticipantId(feature, participant.getId())
				.map(ClientFeatureSetting::isEnabled)
				.orElseGet(() -> typeRule(feature, participant.getParticipantType()));
	}

	@Override
	public boolean isEnabled(ClientFeature feature, String participantId) {

		return participantRepository.findById(participantId)
				.map(participant -> isEnabled(feature, participant))
				.orElse(false);
	}

	@Override
	public boolean isEnabledForCurrentClient(ClientFeature feature) {

		return isEnabled(feature, WebUtil.getParticipantId());
	}

	@Override
	public Map<ClientFeature, Boolean> resolveAll(Participant participant) {

		Map<ClientFeature, Boolean> resolved = new EnumMap<>(ClientFeature.class);

		if (participant == null) {
			for (ClientFeature feature : ClientFeature.values()) {
				resolved.put(feature, false);
			}
			return resolved;
		}

		// Two queries, not one per feature: the sidebar asks about every feature on every page render.
		Map<ClientFeature, Boolean> typeRules = new HashMap<>();
		repository.findAllByParticipantTypeAndParticipantIdIsNull(participant.getParticipantType())
				.forEach(setting -> typeRules.put(setting.getFeature(), setting.isEnabled()));

		Map<ClientFeature, Boolean> overrides = new HashMap<>();
		repository.findAllByParticipantId(participant.getId())
				.forEach(setting -> overrides.put(setting.getFeature(), setting.isEnabled()));

		for (ClientFeature feature : ClientFeature.values()) {
			resolved.put(feature, overrides.getOrDefault(feature,
					typeRules.getOrDefault(feature, false)));
		}

		return resolved;
	}

	@Override
	public List<ClientFeatureMatrixDto> getMatrix() {

		Map<ParticipantType, Map<ClientFeature, Boolean>> rules = new EnumMap<>(ParticipantType.class);
		ClientFeature.clientTypes().forEach(type -> rules.put(type, new HashMap<>()));

		repository.findAllByParticipantIdIsNull().forEach(setting ->
				rules.computeIfAbsent(setting.getParticipantType(), type -> new HashMap<>())
						.put(setting.getFeature(), setting.isEnabled()));

		List<ClientFeatureMatrixDto> matrix = new ArrayList<>();
		for (ClientFeature feature : ClientFeature.values()) {
			matrix.add(ClientFeatureMatrixDto.builder()
					.feature(feature)
					.label(feature.getLabel())
					.description(feature.getDescription())
					.clientOverridable(feature.isClientOverridable())
					.corporateEnabled(rules.get(ParticipantType.CORPORATE)
							.getOrDefault(feature, false))
					.individualEnabled(rules.get(ParticipantType.INDIVIDUAL)
							.getOrDefault(feature, false))
					.build());
		}

		return matrix;
	}

	@Override
	@SneakyThrows
	public List<ClientFeatureMatrixDto> updateMatrix(List<ClientFeatureMatrixDto> matrix) {

		if (matrix == null || matrix.isEmpty()) {
			throw new ValidationException("No feature settings submitted");
		}

		List<String> changes = new ArrayList<>();

		for (ClientFeatureMatrixDto row : matrix) {
			if (row.getFeature() == null) {
				throw new ValidationException("Unknown feature submitted");
			}
			applyTypeRule(row.getFeature(), ParticipantType.CORPORATE, row.isCorporateEnabled(), changes);
			applyTypeRule(row.getFeature(), ParticipantType.INDIVIDUAL, row.isIndividualEnabled(), changes);
		}

		if (changes.isEmpty()) {
			throw new ValidationException("No changes detected");
		}

		log.info("User [{}] updated client features: {}", WebUtil.getUserFullName(), String.join(", ", changes));

		return getMatrix();
	}

	@Override
	@SneakyThrows
	public List<ClientFeatureOverrideDto> getClientOverrides(String participantId) {

		var participant = findClient(participantId);

		Map<ClientFeature, Boolean> overrides = new HashMap<>();
		repository.findAllByParticipantId(participantId)
				.forEach(setting -> overrides.put(setting.getFeature(), setting.isEnabled()));

		List<ClientFeatureOverrideDto> exceptions = new ArrayList<>();
		for (ClientFeature feature : ClientFeature.clientOverridableFeatures()) {
			boolean typeEnabled = typeRule(feature, participant.getParticipantType());
			Boolean override = overrides.get(feature);

			exceptions.add(ClientFeatureOverrideDto.builder()
					.feature(feature)
					.label(feature.getLabel())
					.description(feature.getDescription())
					.typeEnabled(typeEnabled)
					.override(override)
					.effectiveEnabled(override != null ? override : typeEnabled)
					.build());
		}

		return exceptions;
	}

	@Override
	@SneakyThrows
	public List<ClientFeatureOverrideDto> setClientOverride(String participantId, ClientFeature feature,
	                                                        Boolean enabled) {

		var participant = findClient(participantId);

		if (feature == null || !feature.isClientOverridable()) {
			throw new ValidationException("This feature cannot be set for a single client");
		}

		var existing = repository.findFirstByFeatureAndParticipantId(feature, participantId);

		if (enabled == null) {
			// Clearing the exception returns the client to its type's rule — the row is removed rather
			// than written as "false", or a later change to the type rule would never reach this client.
			existing.ifPresent(repository::delete);
			log.info("User [{}] cleared the {} exception for client [{}]",
					WebUtil.getUserFullName(), feature, participantId);
			return getClientOverrides(participantId);
		}

		var setting = existing.orElseGet(() -> ClientFeatureSetting.builder()
				.feature(feature)
				.participantType(participant.getParticipantType())
				.participantId(participantId)
				.build());
		setting.setEnabled(enabled);
		repository.saveAndFlush(setting);

		log.info("User [{}] set the {} exception for client [{}] to {}",
				WebUtil.getUserFullName(), feature, participantId, enabled);

		return getClientOverrides(participantId);
	}

	@Override
	public void seedMissingCells() {

		int seeded = 0;

		for (ClientFeature feature : ClientFeature.values()) {
			for (ParticipantType type : ClientFeature.clientTypes()) {
				if (repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(feature, type)
						.isPresent()) {
					continue;
				}
				repository.saveAndFlush(ClientFeatureSetting.builder()
						.feature(feature)
						.participantType(type)
						.enabled(feature.seedDefaultFor(type))
						.build());
				seeded++;
			}
		}

		log.info("Client features: seeded {} missing cell(s) from their declared defaults", seeded);
	}

	/** A type's rule for a feature. Missing row = off, per the matrix's contract. */
	private boolean typeRule(ClientFeature feature, ParticipantType participantType) {

		return repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(feature, participantType)
				.map(ClientFeatureSetting::isEnabled)
				.orElse(false);
	}

	@SneakyThrows
	private Participant findClient(String participantId) {

		return participantRepository.findById(participantId)
				.orElseThrow(() -> new ValidationException(
						String.format("Unknown participant id %s", participantId)));
	}

	private void applyTypeRule(ClientFeature feature, ParticipantType type, boolean enabled,
	                           List<String> changes) {

		var existing = repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(feature, type);

		if (existing.isPresent() && existing.get().isEnabled() == enabled) {
			return;
		}

		var setting = existing.orElseGet(() -> ClientFeatureSetting.builder()
				.feature(feature)
				.participantType(type)
				.build());
		setting.setEnabled(enabled);
		repository.saveAndFlush(setting);

		changes.add(String.format("%s/%s -> %s", feature, type, enabled));
	}
}
