package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.mapper.ApprovalTierMapper;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ApprovalTierAuditLogRepository;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApprovalTierServiceImplTest {

	private static final String PID = "participant-xyz";

	@Mock private ApprovalTierRepository repository;
	@Mock private ApprovalTierAuditLogRepository auditLogRepository;
	@Mock private ApprovalTierMapper tierMapper;
	@Mock private ObjectMapper objectMapper;
	@Mock private ServiceConfig serviceConfig;
	@Mock private UserService userService;

	private ApprovalTierServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ApprovalTierServiceImpl(repository, auditLogRepository, tierMapper,
				objectMapper, serviceConfig, userService);
	}

	private static ApprovalTier tier(int level, int requiredApprovals) {
		return ApprovalTier.builder()
				.participantId(PID).name("Tier " + level)
				.tierLevel(level).requiredApprovals(requiredApprovals)
				.build();
	}

	private static QueuedActionEvent approvedAtTier(int tierLevel) {
		return QueuedActionEvent.builder()
				.status(ApprovalStatus.APPROVED).tierLevel(tierLevel).build();
	}

	@Nested
	@DisplayName("captureQuorumSnapshot()")
	class CaptureQuorumSnapshot {

		@Test
		void capturesRequiredApprovalsForTiersUpToRequiredTierOnly() {
			when(repository.findAllByParticipantIdOrderByTierLevelAsc(PID))
					.thenReturn(List.of(tier(1, 2), tier(2, 1), tier(3, 3)));

			Map<Integer, Integer> snapshot = service.captureQuorumSnapshot(PID, 2);

			assertThat(snapshot).containsOnly(Map.entry(1, 2), Map.entry(2, 1));   // tier 3 excluded
		}
	}

	@Nested
	@DisplayName("isParallelComplete()")
	class IsParallelComplete {

		@Test
		void completeWhenEveryTierMeetsItsSnapshotQuorumWithoutTouchingLiveConfig() {
			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).requiredTier(2)
					.tierQuorumSnapshot(new HashMap<>(Map.of(1, 2, 2, 1)))
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(approvedAtTier(1));
			qa.getActionEvents().add(approvedAtTier(1));   // tier 1: 2 of 2
			qa.getActionEvents().add(approvedAtTier(2));   // tier 2: 1 of 1

			assertThat(service.isParallelComplete(qa)).isTrue();
			// Quorum comes from the snapshot — live tier config must not be consulted.
			verify(repository, never()).findFirstByParticipantIdAndTierLevel(anyString(), anyInt());
		}

		@Test
		void incompleteWhenATierIsShortOfItsSnapshotQuorum() {
			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).requiredTier(1)
					.tierQuorumSnapshot(new HashMap<>(Map.of(1, 2)))
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(approvedAtTier(1));   // tier 1: only 1 of 2

			assertThat(service.isParallelComplete(qa)).isFalse();
			verify(repository, never()).findFirstByParticipantIdAndTierLevel(anyString(), anyInt());
		}

		@Test
		void fallsBackToLiveConfigOnlyForLegacyActionsWithoutASnapshot() {
			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).requiredTier(1)
					.tierQuorumSnapshot(new HashMap<>())   // legacy: no snapshot captured
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(approvedAtTier(1));
			when(repository.findFirstByParticipantIdAndTierLevel(PID, 1))
					.thenReturn(Optional.of(tier(1, 1)));

			assertThat(service.isParallelComplete(qa)).isTrue();   // live config: tier 1 needs 1
		}
	}

	@Nested
	@DisplayName("getTierContext() — per-member approval state")
	class MemberApprovalState {

		private User user(String id, String first, String last) {
			User u = User.builder().firstName(first).lastName(last).build();
			u.setId(id);
			return u;
		}

		@Test
		void marksMembersApprovedOrPendingByUserId() {
			ApprovalTier t1 = tier(1, 1);
			t1.setMembers(new LinkedHashSet<>(List.of(
					user("u1", "Munya", "Brown"), user("u2", "Peter", "Banda"))));
			when(repository.findAllByParticipantIdOrderByTierLevelAsc(PID)).thenReturn(List.of(t1));
			when(serviceConfig.isShowApproverNamesToInitiator()).thenReturn(true);

			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).authType(AuthType.TIERED).currentTier(1).requiredTier(1)
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("u1").tierLevel(1).status(ApprovalStatus.APPROVED).build());

			TierContextDto ctx = service.getTierContext(qa, "viewer");

			assertThat(ctx.getTiers().get(0).getMembers())
					.extracting(TierContextDto.TierMember::getName, TierContextDto.TierMember::getStatus)
					.containsExactlyInAnyOrder(
							tuple("Munya Brown", "APPROVED"),   // u1 has an APPROVED event at tier 1
							tuple("Peter Banda", "PENDING"));    // u2 hasn't acted
		}
	}
}
