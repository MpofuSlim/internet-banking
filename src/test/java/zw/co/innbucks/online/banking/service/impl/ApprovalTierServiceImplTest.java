package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierLimitDto;
import zw.co.innbucks.online.banking.domain.dto.TierContextDto;
import zw.co.innbucks.online.banking.domain.enums.ApprovalState;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.mapper.ApprovalTierMapper;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierLimit;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.QueuedActionEvent;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.ApprovalTierAuditLogRepository;
import zw.co.innbucks.online.banking.repository.ApprovalTierRepository;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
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
	@Mock private SystemSettingService systemSettingService;
	@Mock private UserService userService;

	private ApprovalTierServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new ApprovalTierServiceImpl(repository, auditLogRepository, tierMapper,
				objectMapper, systemSettingService, userService);
	}

	private static ApprovalTier tier(int level, int requiredApprovals) {
		return ApprovalTier.builder()
				.participantId(PID).name("Level " + level)
				.tierLevel(level).requiredApprovals(requiredApprovals)
				.build();
	}

	private static User member(String id) {
		User u = User.builder().firstName("First").lastName(id).build();
		u.setId(id);
		return u;
	}

	private static ApprovalTier tierWithMembers(int level, int requiredApprovals, String... memberIds) {
		ApprovalTier t = tier(level, requiredApprovals);
		t.setMembers(new LinkedHashSet<>(Arrays.stream(memberIds)
				.map(ApprovalTierServiceImplTest::member).toList()));
		return t;
	}

	private void stubTiers(ApprovalTier... tiers) {
		when(repository.findAllByParticipantIdOrderByTierLevelAsc(PID)).thenReturn(List.of(tiers));
	}

	private static QueuedActionEvent completedApproval(String userId, Integer level) {
		// COMPLETED is required — quorum counting ignores events that never finished the
		// approval gate sequence (see countCompletedApprovals).
		return QueuedActionEvent.builder()
				.createdBy(userId).status(ApprovalStatus.APPROVED).tierLevel(level)
				.state(ApprovalState.COMPLETED).build();
	}

	@Nested
	@DisplayName("captureQuorumSnapshot()")
	class CaptureQuorumSnapshot {

		@Test
		void capturesRequiredApprovalsForLevelsUpToRequiredLevelOnly() {
			stubTiers(tier(1, 2), tier(2, 1), tier(3, 3));

			Map<Integer, Integer> snapshot = service.captureQuorumSnapshot(PID, 2);

			assertThat(snapshot).containsOnly(Map.entry(1, 2), Map.entry(2, 1));   // level 3 excluded
		}
	}

	@Nested
	@DisplayName("QueuedAction.countCompletedApprovals() — the quorum counting rule")
	class CountCompletedApprovals {

		@Test
		void countsOnlyApprovedEventsThatCompletedTheGateSequence() {
			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).requiredTier(1)
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(completedApproval("a", 1));
			qa.getActionEvents().add(completedApproval("b", 3));   // higher level — still counts
			qa.getActionEvents().add(QueuedActionEvent.builder()   // rejected — not an approval
					.createdBy("c").status(ApprovalStatus.REJECTED)
					.state(ApprovalState.COMPLETED).build());
			qa.getActionEvents().add(QueuedActionEvent.builder()   // never completed — excluded
					.createdBy("d").status(ApprovalStatus.APPROVED).build());

			assertThat(qa.countCompletedApprovals()).isEqualTo(2);
		}

		@Test
		void nullSafeOnMissingEvents() {
			assertThat(QueuedAction.builder().build().countCompletedApprovals()).isZero();
		}
	}

	@Nested
	@DisplayName("authorityLevelOf() / isEligibleApprover() — at-or-above threshold")
	class AuthorityThreshold {

		@Test
		void authorityLevelIsTheUsersOwnLevel() {
			stubTiers(tierWithMembers(1, 1, "junior"), tierWithMembers(3, 1, "director"));

			assertThat(service.authorityLevelOf(PID, "director")).isEqualTo(3);
			assertThat(service.authorityLevelOf(PID, "junior")).isEqualTo(1);
			assertThat(service.authorityLevelOf(PID, "stranger")).isNull();
		}

		// The core threshold semantic — and the reason a member never needs to hold two
		// levels: a senior approver's signature covers any lower level's requirement.
		@Test
		void higherLevelQualifiesForLowerLevelRequirement() {
			stubTiers(tierWithMembers(1, 1, "junior"), tierWithMembers(3, 1, "director"));

			assertThat(service.isEligibleApprover(PID, "director", 1)).isTrue();
			assertThat(service.isEligibleApprover(PID, "director", 3)).isTrue();
		}

		@Test
		void lowerLevelDoesNotQualifyForHigherRequirement() {
			stubTiers(tierWithMembers(1, 1, "junior"), tierWithMembers(3, 1, "director"));

			assertThat(service.isEligibleApprover(PID, "junior", 2)).isFalse();
			assertThat(service.isEligibleApprover(PID, "stranger", 1)).isFalse();
		}
	}

	@Nested
	@DisplayName("validateTiers() — one level per user + cumulative pools")
	class ValidateTiersRules {

		private ApprovalTierDto tierDto(int level, int requiredApprovals, List<String> memberIds) {
			return ApprovalTierDto.builder()
					.name("Level " + level).tierLevel(level)
					.requiredApprovals(requiredApprovals)
					.memberIds(memberIds)
					.limits(List.of(ApprovalTierLimitDto.builder()
							.currency(Currency.USD)
							.maxAmount(BigDecimal.valueOf(1000L * level))
							.build()))
					.build();
		}

		// One authority level per user — overlapping memberships made quorum satisfaction
		// order-dependent (a shared member's single vote could starve the level that needed
		// them); disjoint levels remove the problem by construction.
		@Test
		void userOnTwoLevelsIsRejected() {
			List<ApprovalTierDto> tiers = List.of(
					tierDto(1, 1, List.of("userA", "userB")),
					tierDto(2, 1, List.of("userA")));

			assertThatThrownBy(() -> service.validateTiers(PID, tiers))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("one approval level");
		}

		// A level's quorum draws on users at that level OR ABOVE — so a level can be valid
		// with fewer own members than its quorum, as long as seniors cover the gap.
		@Test
		void seniorMembersCountTowardALowerLevelsQuorum() {
			List<ApprovalTierDto> tiers = List.of(
					tierDto(1, 2, List.of("userA")),          // own members: 1, quorum: 2
					tierDto(2, 1, List.of("userB")));         // senior pool covers level 1

			assertThatCode(() -> service.validateTiers(PID, tiers)).doesNotThrowAnyException();
		}

		@Test
		void quorumExceedingTheCumulativePoolIsRejected() {
			List<ApprovalTierDto> tiers = List.of(
					tierDto(1, 3, List.of("userA")),          // pool at >=1 is {A, B} = 2 < 3
					tierDto(2, 1, List.of("userB")));

			assertThatThrownBy(() -> service.validateTiers(PID, tiers))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("level 1 or higher");
		}
	}

	@Nested
	@DisplayName("determineRequiredTier() — amount routing")
	class DetermineRequiredTier {

		private ApprovalTier tierWithLimit(int level, long usdMax) {
			ApprovalTier t = tier(level, 1);
			t.setLimits(Set.of(ApprovalTierLimit.builder()
					.approvalTier(t).currency(Currency.USD)
					.maxAmount(BigDecimal.valueOf(usdMax)).build()));
			return t;
		}

		@Test
		void routesToTheLowestLevelWhoseLimitCoversTheAmount() throws Exception {
			stubTiers(tierWithLimit(1, 1_000), tierWithLimit(2, 10_000));

			assertThat(service.determineRequiredTier(PID, BigDecimal.valueOf(5_000), Currency.USD))
					.isEqualTo(2);
		}

		// Boundary semantics: an amount EXACTLY on a level's limit belongs to that level
		// (inclusive <=), not the next one up.
		@Test
		void amountExactlyOnTheLimitStaysInThatLevel() throws Exception {
			stubTiers(tierWithLimit(1, 1_000), tierWithLimit(2, 10_000));

			assertThat(service.determineRequiredTier(PID, BigDecimal.valueOf(1_000), Currency.USD))
					.isEqualTo(1);
		}

		// The top level is the absolute ceiling — amounts above it are rejected at initiation,
		// never silently routed to the top level.
		@Test
		void amountAboveTheTopLevelCeilingIsRejected() {
			stubTiers(tierWithLimit(1, 1_000), tierWithLimit(2, 10_000));

			assertThatThrownBy(() -> service.determineRequiredTier(PID, BigDecimal.valueOf(10_001), Currency.USD))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("exceeds the highest approval level limit");
		}

		@Test
		void currencyWithoutALimitIsRejected() {
			stubTiers(tierWithLimit(1, 1_000));

			assertThatThrownBy(() -> service.determineRequiredTier(PID, BigDecimal.valueOf(100), Currency.ZWG))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not configured for currency");
		}

		@Test
		void noLevelsConfiguredIsRejected() {
			stubTiers();

			assertThatThrownBy(() -> service.determineRequiredTier(PID, BigDecimal.valueOf(100), Currency.USD))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("not configured for this client");
		}
	}

	@Nested
	@DisplayName("saveTiers() — member resolution")
	class SaveTiersMemberResolution {

		private ApprovalTierDto tierDto(String... memberIds) {
			return ApprovalTierDto.builder()
					.name("Level 1").tierLevel(1).requiredApprovals(1)
					.memberIds(List.of(memberIds))
					.limits(List.of(ApprovalTierLimitDto.builder()
							.currency(Currency.USD).maxAmount(BigDecimal.valueOf(1000)).build()))
					.build();
		}

		// REGRESSION: resolveMembers silently skipped ids that didn't resolve to a client user
		// (other client's user / unknown / archived), persisting FEWER members than validation
		// approved against — the quorum could exceed the eligible pool and stall.
		@Test
		void unresolvableMemberIdFailsTheSaveBeforeAnyMutation() {
			when(repository.findAllByParticipantIdOrderByTierLevelAsc(PID)).thenReturn(List.of());
			when(userService.getProfileMember(PID, "ghost-user")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.saveTiers(PID, List.of(tierDto("ghost-user"))))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("cannot act at this client");

			verify(repository, never()).saveAndFlush(any(ApprovalTier.class));
		}

		/**
		 * Members are resolved through getProfileMember, not getClientUser: since multi-profile access, "someone
		 * who may approve here" includes a user reaching this client through active profile access. Resolving
		 * native-only made a linked approver unaddable to any tier — so authorityLevelOf returned null and
		 * isEligibleApprover refused their vote, while approver discovery went on emailing them. Notified, then
		 * refused.
		 */
		@Test
		void aProfileAccessHolderCanBeSavedAsATierMember() throws Exception {
			MockSecurityContext.setDefaultUser();   // writeAuditLog reads WebUtil.getUserId()
			try {
				when(repository.findAllByParticipantIdOrderByTierLevelAsc(PID)).thenReturn(List.of());
				when(repository.saveAndFlush(any(ApprovalTier.class))).thenAnswer(i -> i.getArgument(0));

				// Not native to PID — their own participant is elsewhere; they reach this client on a link.
				when(userService.getProfileMember(PID, "linked-approver"))
						.thenReturn(Optional.of(member("linked-approver")));

				List<ApprovalTier> saved = service.saveTiers(PID, List.of(tierDto("linked-approver")));

				assertThat(saved).singleElement()
						.satisfies(t -> assertThat(t.getMembers()).extracting(User::getId)
								.containsExactly("linked-approver"));
			} finally {
				MockSecurityContext.clear();
			}
		}
	}

	@Nested
	@DisplayName("saveTiers() — limits rebuild")
	class SaveTiersLimits {

		@BeforeEach
		void auth() {
			MockSecurityContext.setDefaultUser();
		}

		@AfterEach
		void clearAuth() {
			MockSecurityContext.clear();
		}

		// REGRESSION: limits is a Set, and AbstractEntity's @Data equals compares only the
		// audit fields — all null on unsaved limits, so every new limit was "equal" and the
		// second currency silently vanished on each save. ApprovalTierLimit now defines its
		// identity by currency.
		@Test
		void everyCurrencySurvivesTheSave() throws Exception {
			when(repository.findAllByParticipantIdOrderByTierLevelAsc(PID)).thenReturn(List.of());
			when(repository.saveAndFlush(any(ApprovalTier.class))).thenAnswer(i -> i.getArgument(0));
			when(userService.getProfileMember(PID, "userA")).thenReturn(Optional.of(member("userA")));

			ApprovalTierDto dto = ApprovalTierDto.builder()
					.name("Operations").tierLevel(1).requiredApprovals(1)
					.memberIds(List.of("userA"))
					.limits(List.of(
							ApprovalTierLimitDto.builder().currency(Currency.USD)
									.maxAmount(BigDecimal.valueOf(10_000)).build(),
							ApprovalTierLimitDto.builder().currency(Currency.ZWG)
									.maxAmount(BigDecimal.valueOf(500_000)).build()))
					.build();

			List<ApprovalTier> saved = service.saveTiers(PID, List.of(dto));

			assertThat(saved.get(0).getLimits())
					.extracting(ApprovalTierLimit::getCurrency)
					.containsExactlyInAnyOrder(Currency.USD, Currency.ZWG);
		}
	}

	@Nested
	@DisplayName("getRequiredApprovals() — fail closed")
	class GetRequiredApprovals {

		// REGRESSION: a missing level row used to default the quorum to 0, which auto-satisfies
		// "approved >= needed" — an approval could complete with zero votes.
		@Test
		void missingLevelThrowsInsteadOfDefaultingToZero() {
			when(repository.findFirstByParticipantIdAndTierLevel(PID, 3)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.getRequiredApprovals(PID, 3))
					.isInstanceOf(IllegalStateException.class)
					.hasMessageContaining("not configured");
		}
	}

	@Nested
	@DisplayName("getTierContext() — required-level view")
	class TierContext {

		@Test
		void buildsRequiredLevelViewWithQualifyingPoolAndStatuses() {
			ApprovalTier l1 = tierWithMembers(1, 1, "junior");           // below required — excluded
			ApprovalTier l2 = tierWithMembers(2, 2, "manager");
			l2.setName("Management");
			ApprovalTier l3 = tierWithMembers(3, 1, "director");
			stubTiers(l1, l2, l3);
			when(systemSettingService.isShowApproverNamesToInitiator()).thenReturn(true);

			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).authType(AuthType.TIERED).requiredTier(2)
					.tierQuorumSnapshot(new HashMap<>(Map.of(2, 2)))
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(completedApproval("manager", 2));

			TierContextDto ctx = service.getTierContext(qa, "viewer");

			assertThat(ctx.getRequiredLevel()).isEqualTo(2);
			assertThat(ctx.getRequiredLevelName()).isEqualTo("Management");
			assertThat(ctx.getRequiredApprovals()).isEqualTo(2);          // from the snapshot
			assertThat(ctx.getApprovedCount()).isEqualTo(1);
			assertThat(ctx.getQualifyingApproverCount()).isEqualTo(2);    // manager + director
			assertThat(ctx.getQualifyingApprovers())
					.extracting(TierContextDto.TierMember::getName, TierContextDto.TierMember::getStatus)
					.containsExactlyInAnyOrder(
							tuple("First manager", "APPROVED"),
							tuple("First director", "PENDING"));
		}

		@Test
		void poisonEventDoesNotLockApproverOutOfTheTierUi() {
			// 1.1.1 lockout, reopened for TIERED: an approver whose prior attempt left a poison
			// event (APPROVED/state=null — a refused 2FA token that committed) is re-enabled
			// server-side, but the tier UI must also keep showing them the approve button and must
			// NOT mislabel them as APPROVED in the qualifying panel.
			stubTiers(tierWithMembers(2, 2, "manager"));
			when(systemSettingService.isShowApproverNamesToInitiator()).thenReturn(true);

			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).authType(AuthType.TIERED).requiredTier(2).createdBy("initiator")
					.tierQuorumSnapshot(new HashMap<>(Map.of(2, 2)))
					.actionEvents(new ArrayList<>())
					.build();
			qa.getActionEvents().add(QueuedActionEvent.builder()
					.createdBy("manager").status(ApprovalStatus.APPROVED).state(null).build());

			TierContextDto ctx = service.getTierContext(qa, "manager");

			assertThat(ctx.isCurrentUserCanApprove()).isTrue();          // not locked out
			assertThat(ctx.getApprovedCount()).isEqualTo(0);             // poison event uncounted
			assertThat(ctx.getQualifyingApprovers())
					.extracting(TierContextDto.TierMember::getName, TierContextDto.TierMember::getStatus)
					.containsExactly(tuple("First manager", "PENDING")); // not APPROVED
		}

		@Test
		void namesAreWithheldWhenExposureIsDisabledButCountsRemain() {
			stubTiers(tierWithMembers(1, 1, "approver"));
			when(systemSettingService.isShowApproverNamesToInitiator()).thenReturn(false);

			QueuedAction qa = QueuedAction.builder()
					.clientId(PID).authType(AuthType.TIERED).requiredTier(1)
					.tierQuorumSnapshot(new HashMap<>(Map.of(1, 1)))
					.actionEvents(new ArrayList<>())
					.build();

			TierContextDto ctx = service.getTierContext(qa, "viewer");

			assertThat(ctx.getQualifyingApprovers()).isNull();
			assertThat(ctx.getQualifyingApproverCount()).isEqualTo(1);
		}
	}
}
