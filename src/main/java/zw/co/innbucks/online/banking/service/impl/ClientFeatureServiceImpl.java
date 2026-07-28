package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureMatrixDto;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureOverrideDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.model.ClientFeatureSetting;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.repository.ClientFeatureSettingRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.SystemSettingRepository;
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

	private static final String AUDIT_RESOURCE_TYPE = "ClientFeatureSetting";

	private final ClientFeatureSettingRepository repository;
	// Repository, not ParticipantService: ParticipantServiceImpl is already a dependency of UserService,
	// and going through the service here would risk closing another constructor cycle. A type lookup is
	// all this needs.
	private final ParticipantRepository          participantRepository;
	// Only the one-time legacy-flag migration touches this — the matrix itself never reads SystemSetting.
	private final SystemSettingRepository        systemSettingRepository;
	private final AuditEventPublisher            auditEventPublisher;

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
		Boolean previousOverride = existing.map(ClientFeatureSetting::isEnabled).orElse(null);

		if (enabled == null) {
			// Clearing the exception returns the client to its type's rule — the row is removed rather
			// than written as "false", or a later change to the type rule would never reach this client.
			existing.ifPresent(repository::delete);
			log.info("User [{}] cleared the {} exception for client [{}]",
					WebUtil.getUserFullName(), feature, participantId);
			publishOverrideChanged(feature, participant, previousOverride, null);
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

		publishOverrideChanged(feature, participant, previousOverride, enabled);

		return getClientOverrides(participantId);
	}

	/**
	 * Records an exception being granted, changed, or cleared. resourceId is the CLIENT, not the setting
	 * row: clearing deletes the row, so its id is not a stable handle, and the question this record answers
	 * — "what was done to this client?" — is asked by searching the client.
	 *
	 * @param newOverride null = the exception was cleared and the client returns to its type's rule.
	 */
	private void publishOverrideChanged(ClientFeature feature, Participant participant,
	                                    Boolean previousOverride, Boolean newOverride) {

		var event = AuditEvent.builder()
				.action(AuditAction.CLIENT_FEATURE_EXCEPTION_CHANGED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(participant.getId())
				.build();
		event.with("feature", feature.name());
		event.with("clientName", participant.getName());
		event.with("clientType", participant.getParticipantType().name());
		event.with("previousOverride", previousOverride);
		event.with("newOverride", newOverride);
		event.with("cleared", newOverride == null);
		// What the client falls back to once the exception is gone — without it, a cleared record does not
		// say whether the client kept the feature or lost it.
		event.with("typeRuleEnabled", typeRule(feature, participant.getParticipantType()));
		auditEventPublisher.publish(event);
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

	@Override
	public void retireLegacyFeatureFlags() {

		// Once the flag is gone the matrix is the only gate, so the migrating boot must leave the cells
		// saying what the environment actually ran with. Every branch below is guarded on the flag row
		// still being present, so it runs on that boot only and a later operator toggle is never clobbered
		// on a subsequent restart. The old flags were system-wide, so they apply to BOTH client types; ops
		// narrows a feature to one type afterwards on the Client Features screen.

		// Telegraphic is NOT value-preserving, deliberately: it is unfinished and ships dark everywhere in
		// this release, whatever its flag said. It is also the one migrated feature that already had matrix
		// cells (seeded corporate-ON) as well as a flag, so without this it would go LIVE for corporates the
		// moment the flag is dropped. Forced OFF once; ops turns it on when International Banking are ready.
		if (systemSettingRepository.findByKey("TELEGRAPHIC_TRANSFER_ENABLED").isPresent()) {
			forceTypeRuleOff(ClientFeature.TELEGRAPHIC_TRANSFER);
		}

		// ZIPIT and multi-profile ARE value-preserving. Both are new constants whose cells seed OFF, so
		// without this a capability that is live TODAY goes dark on deploy and stays dark until somebody
		// notices. Multi-profile is ON in production: users who sign in once and switch between companies
		// would silently lose the profile switcher for as long as it took to spot it.
		migrateFlagOntoMatrix("ZIPIT_ENABLED", ClientFeature.ZIPIT);
		migrateFlagOntoMatrix("MULTI_PROFILE_ACCESS_ENABLED", ClientFeature.MULTI_PROFILE_ACCESS);

		// The three flags whose gating moved onto this matrix. Left behind they are dead config a future
		// reader would mistake for a live switch, and the System Settings screen would keep listing them.
		List<String> legacyKeys = List.of(
				"ZIPIT_ENABLED", "TELEGRAPHIC_TRANSFER_ENABLED", "MULTI_PROFILE_ACCESS_ENABLED");
		int settingsRemoved = 0;
		for (String key : legacyKeys) {
			var existing = systemSettingRepository.findByKey(key);
			if (existing.isPresent()) {
				systemSettingRepository.delete(existing.get());
				settingsRemoved++;
			}
		}

		// UTILITY_PAYMENTS was split into AIRTIME + ZIMRA_CUSTOMS_DUTY + ZIMRA_DOMESTIC_TAX. Its rows can no
		// longer bind to a ClientFeature constant, so any query that loads all rows (the matrix screen,
		// per-request resolution) would throw on them — they MUST go, hence a native delete by the stored
		// string. The replacement cells were already seeded from their declared defaults by
		// seedMissingCells (which runs first), so no client's effective access changes.
		int matrixRowsRemoved = repository.deleteByFeatureName("UTILITY_PAYMENTS");

		if (settingsRemoved > 0 || matrixRowsRemoved > 0) {
			log.info("Retired legacy feature flags: removed {} SystemSetting row(s) and {} orphaned "
					+ "UTILITY_PAYMENTS matrix row(s)", settingsRemoved, matrixRowsRemoved);
		}
	}

	/** Forces both type-rule cells of a feature to OFF. Used once when a feature that had live cells is
	 *  migrated to "ships dark"; per-client exceptions are left untouched. */
	private void forceTypeRuleOff(ClientFeature feature) {

		for (ParticipantType type : ClientFeature.clientTypes()) {
			repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(feature, type)
					.filter(ClientFeatureSetting::isEnabled)
					.ifPresent(cell -> {
						cell.setEnabled(false);
						repository.saveAndFlush(cell);
						log.info("Migration: forced {}/{} OFF (ships dark; enable per environment)", feature, type);
					});
		}
	}

	/**
	 * Carries a retired system flag's value onto its feature's two type-rule cells, so the environment keeps
	 * the behaviour it had before the flag was removed.
	 *
	 * <p>No-ops when the flag row is absent — which is both "already migrated" (the row was deleted on the
	 * migrating boot) and "never existed here". Either way the seeded defaults stand and a later operator
	 * toggle survives every restart. Per-client exceptions are deliberately left untouched: they are a
	 * decision about one client, not something a global flag ever expressed.
	 */
	private void migrateFlagOntoMatrix(String legacyKey, ClientFeature feature) {

		var flag = systemSettingRepository.findByKey(legacyKey);
		if (flag.isEmpty()) {
			return;
		}
		boolean flagEnabled = flag.get().isEnabled();

		for (ParticipantType type : ClientFeature.clientTypes()) {
			repository.findFirstByFeatureAndParticipantTypeAndParticipantIdIsNull(feature, type)
					// Only write a cell that actually disagrees with the flag, so the log names real changes.
					.filter(cell -> cell.isEnabled() != flagEnabled)
					.ifPresent(cell -> {
						cell.setEnabled(flagEnabled);
						repository.saveAndFlush(cell);
						log.info("Migration: forced {}/{} {} to match the retired {} flag",
								feature, type, flagEnabled ? "ON" : "OFF", legacyKey);
					});
		}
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

		// Null when the cell had no row at all — which resolves to OFF, but is not the same thing as a
		// row that says OFF, and the trail should not claim otherwise.
		Boolean previouslyEnabled = existing.map(ClientFeatureSetting::isEnabled).orElse(null);

		var setting = existing.orElseGet(() -> ClientFeatureSetting.builder()
				.feature(feature)
				.participantType(type)
				.build());
		setting.setEnabled(enabled);
		repository.saveAndFlush(setting);

		// One record per changed cell, not one per save: this withdraws or restores a capability for every
		// client of a type at once, and "who turned batch payments off for corporates" must be answerable
		// by searching that feature — not by reading a list buried in a single lump record.
		var event = AuditEvent.builder()
				.action(AuditAction.CLIENT_FEATURE_CHANGED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(setting.getId())
				.build();
		event.with("feature", feature.name());
		event.with("clientType", type.name());
		event.with("previouslyEnabled", previouslyEnabled);
		event.with("enabled", enabled);
		auditEventPublisher.publish(event);

		changes.add(String.format("%s/%s -> %s", feature, type, enabled));
	}
}
