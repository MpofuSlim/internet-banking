package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;
import zw.co.innbucks.online.banking.repository.SystemSettingRepository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemSettingServiceImplTest {

	@Mock
	private SystemSettingRepository repository;

	@Mock
	private AuditEventPublisher auditEventPublisher;

	// Real config, not a mock: the business-rule getters fall back to its values, and the point of the
	// fallback tests is that an environment with no row behaves exactly as the config-server value says.
	private final ServiceConfig serviceConfig = new ServiceConfig();

	private SystemSettingServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new SystemSettingServiceImpl(repository, auditEventPublisher, serviceConfig);
	}

	private SystemSetting setting(String key, String value, boolean enabled) {
		SystemSetting s = SystemSetting.builder()
				.key(key)
				.value(value)
				.enabled(enabled)
				.build();
		s.setId("setting-" + key);
		return s;
	}

	@Nested
	@DisplayName("getRtgsStpThresholds()")
	class Thresholds {

		@Test
		void returnsEmptyWhenMissing() {
			when(repository.findByKey("RTGS_STP_THRESHOLDS")).thenReturn(Optional.empty());
			assertThat(service.getRtgsStpThresholds()).isEmpty();
		}

		@Test
		void returnsEmptyWhenDisabled() {
			when(repository.findByKey("RTGS_STP_THRESHOLDS"))
					.thenReturn(Optional.of(setting("RTGS_STP_THRESHOLDS", "[{\"currency\":\"USD\",\"threshold\":1000}]", false)));
			assertThat(service.getRtgsStpThresholds()).isEmpty();
		}

		@Test
		void returnsParsedWhenEnabled() {
			when(repository.findByKey("RTGS_STP_THRESHOLDS"))
					.thenReturn(Optional.of(setting("RTGS_STP_THRESHOLDS",
							"[{\"currency\":\"USD\",\"threshold\":1000}]", true)));
			assertThat(service.getRtgsStpThresholds()).hasSize(1);
		}
	}

	@Nested
	@DisplayName("getAccountBranches()")
	class Branches {

		@Test
		void returnsEmptyWhenMissing() {
			when(repository.findByKey("BRANCH_CODES")).thenReturn(Optional.empty());
			assertThat(service.getAccountBranches()).isEmpty();
		}

		@Test
		void returnsEmptyWhenDisabled() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", false)));
			assertThat(service.getAccountBranches()).isEmpty();
		}

		@Test
		void returnsBranchesWhenEnabled() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", true)));
			assertThat(service.getAccountBranches()).hasSize(1);
		}
	}

	@Nested
	@DisplayName("validateAccountBranch()")
	class ValidateBranch {

		@Test
		void nullOrBlankPasses() {
			service.validateAccountBranch(null);
			service.validateAccountBranch("");
			verify(repository, never()).findByKey(any());
		}

		@Test
		void knownBranchPasses() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", true)));
			service.validateAccountBranch("BR01");
		}

		@Test
		void unknownBranchThrows() {
			when(repository.findByKey("BRANCH_CODES"))
					.thenReturn(Optional.of(setting("BRANCH_CODES",
							"[{\"code\":\"BR01\",\"name\":\"Main\"}]", true)));
			assertThatThrownBy(() -> service.validateAccountBranch("NOPE"))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Unknown source branch");
		}
	}

	@Nested
	@DisplayName("update()")
	class Update {

		@Test
		void updatesExistingSetting() {
			SystemSetting existing = setting("KEY", "old", true);
			when(repository.findByKey("KEY")).thenReturn(Optional.of(existing));
			when(repository.save(existing)).thenReturn(existing);

			SystemSetting result = service.update("KEY", "new", false);

			assertThat(result.getValue()).isEqualTo("new");
			assertThat(result.isEnabled()).isFalse();
			verify(repository, times(1)).save(existing);
		}

		@Test
		@DisplayName("a settings change is recorded with what it WAS as well as what it now is")
		void recordsTheChangeWithItsBeforeAndAfter() {
			// These are the bank's runtime switches — AUDIT_ENABLED, the RTGS thresholds, branch codes.
			// "Someone changed a setting" is useless on its own; the before value is what makes the
			// record able to answer what actually changed.
			SystemSetting existing = setting("AUDIT_ENABLED", "true", true);
			when(repository.findByKey("AUDIT_ENABLED")).thenReturn(Optional.of(existing));
			when(repository.save(existing)).thenReturn(existing);

			service.update("AUDIT_ENABLED", "false", false);

			var event = ArgumentCaptor.forClass(AuditEvent.class);
			verify(auditEventPublisher).publish(event.capture());

			assertThat(event.getValue().getAction()).isEqualTo(AuditAction.CONFIG_CHANGED);
			assertThat(event.getValue().getDetails())
					.containsEntry("key", "AUDIT_ENABLED")
					.containsEntry("previousValue", "true")
					.containsEntry("newValue", "false")
					.containsEntry("previouslyEnabled", true)
					.containsEntry("enabled", false);
		}

		@Test
		void throwsWhenMissing() {
			when(repository.findByKey("MISSING")).thenReturn(Optional.empty());
			assertThatThrownBy(() -> service.update("MISSING", "val", true))
					.isInstanceOf(IllegalArgumentException.class);
		}

		@Test
		void jsonValueWithInvalidJsonThrows() {
			SystemSetting existing = setting("JSON_KEY", "{}", true);
			existing.setJsonValue(true);
			when(repository.findByKey("JSON_KEY")).thenReturn(Optional.of(existing));

			assertThatThrownBy(() -> service.update("JSON_KEY", "{not-json", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("Invalid JSON");
		}
	}

	@Nested
	@DisplayName("findByKey()")
	class FindByKey {

		@Test
		void delegatesToRepository() {
			SystemSetting s = setting("K", "v", true);
			when(repository.findByKey("K")).thenReturn(Optional.of(s));
			assertThat(service.findByKey("K")).contains(s);
		}
	}

	@Nested
	@DisplayName("screen date-window ceilings")
	class ScreenRangeCeilings {

		@Test
		void eachScreenFallsBackToItsOwnDefaultWhenUnset() {
			when(repository.findByKey("STP_MESSAGES_MAX_RANGE_DAYS")).thenReturn(Optional.empty());
			when(repository.findByKey("RTGS_REVIEW_MAX_RANGE_DAYS")).thenReturn(Optional.empty());
			when(repository.findByKey("TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS")).thenReturn(Optional.empty());

			assertThat(service.getStpMessagesMaxRangeDays()).isEqualTo(31);
			assertThat(service.getRtgsReviewMaxRangeDays()).isEqualTo(31);
			// TT shipped allowing a quarter — the configurable default must not silently narrow it.
			assertThat(service.getTelegraphicTransferMaxRangeDays()).isEqualTo(92);
		}

		@Test
		void anEnabledSettingOverridesTheDefaultWithoutARestart() {
			when(repository.findByKey("STP_MESSAGES_MAX_RANGE_DAYS"))
					.thenReturn(Optional.of(setting("STP_MESSAGES_MAX_RANGE_DAYS", "14", true)));

			assertThat(service.getStpMessagesMaxRangeDays()).isEqualTo(14);
		}

		@Test
		void aDisabledSettingIsIgnored() {
			when(repository.findByKey("STP_MESSAGES_MAX_RANGE_DAYS"))
					.thenReturn(Optional.of(setting("STP_MESSAGES_MAX_RANGE_DAYS", "14", false)));

			assertThat(service.getStpMessagesMaxRangeDays()).isEqualTo(31);
		}

		@Test
		void aNonPositiveValueIsMisconfigurationNotPolicy() {
			// Zero or negative would brick the screen (no selectable range at all).
			when(repository.findByKey("STP_MESSAGES_MAX_RANGE_DAYS"))
					.thenReturn(Optional.of(setting("STP_MESSAGES_MAX_RANGE_DAYS", "0", true)));

			assertThat(service.getStpMessagesMaxRangeDays()).isEqualTo(31);
		}

		@Test
		void aNonNumericValueFallsBackToTheDefault() {
			when(repository.findByKey("STP_MESSAGES_MAX_RANGE_DAYS"))
					.thenReturn(Optional.of(setting("STP_MESSAGES_MAX_RANGE_DAYS", "a month", true)));

			assertThat(service.getStpMessagesMaxRangeDays()).isEqualTo(31);
		}
	}

	@Nested
	@DisplayName("business rules moved off config-server")
	class BusinessRules {

		@Test
		@DisplayName("no row → the config-server value, so a deploy changes nothing on its own")
		void fallsBackToServiceConfigWhenUnset() {
			serviceConfig.setMaxBeneficiariesPerClient(40);
			serviceConfig.setMaxStatementDays(180);
			serviceConfig.setMaxUserPendingActions(7);
			serviceConfig.setStandingOrderMaxMonths(24);
			serviceConfig.setStandingOrderMaxOccurrences(36);
			serviceConfig.setDepartmentSegregationEnabled(false);
			serviceConfig.setRtgsNotificationsEnabled(false);
			serviceConfig.setTelegraphicTransferNotificationsEnabled(false);
			serviceConfig.setShowApproverNamesToInitiator(false);
			when(repository.findByKey(any())).thenReturn(Optional.empty());

			assertThat(service.getMaxBeneficiariesPerClient()).isEqualTo(40);
			assertThat(service.getMaxStatementDays()).isEqualTo(180);
			assertThat(service.getMaxUserPendingActions()).isEqualTo(7);
			assertThat(service.getStandingOrderMaxMonths()).isEqualTo(24);
			assertThat(service.getStandingOrderMaxOccurrences()).isEqualTo(36);
			assertThat(service.isDepartmentSegregationEnabled()).isFalse();
			assertThat(service.isRtgsNotificationsEnabled()).isFalse();
			assertThat(service.isTelegraphicTransferNotificationsEnabled()).isFalse();
			assertThat(service.isShowApproverNamesToInitiator()).isFalse();
		}

		@Test
		void anEnabledRowOverridesTheConfigServerValueWithoutARestart() {
			serviceConfig.setMaxBeneficiariesPerClient(40);
			when(repository.findByKey("MAX_BENEFICIARIES_PER_CLIENT"))
					.thenReturn(Optional.of(setting("MAX_BENEFICIARIES_PER_CLIENT", "100", true)));

			assertThat(service.getMaxBeneficiariesPerClient()).isEqualTo(100);
		}

		@Test
		void aDisabledRowFallsBack() {
			serviceConfig.setMaxBeneficiariesPerClient(40);
			when(repository.findByKey("MAX_BENEFICIARIES_PER_CLIENT"))
					.thenReturn(Optional.of(setting("MAX_BENEFICIARIES_PER_CLIENT", "100", false)));

			assertThat(service.getMaxBeneficiariesPerClient()).isEqualTo(40);
		}

		@Test
		@DisplayName("a zero cap would refuse every client — misconfiguration, not policy")
		void aNonPositiveCapFallsBack() {
			serviceConfig.setMaxBeneficiariesPerClient(40);
			when(repository.findByKey("MAX_BENEFICIARIES_PER_CLIENT"))
					.thenReturn(Optional.of(setting("MAX_BENEFICIARIES_PER_CLIENT", "0", true)));

			assertThat(service.getMaxBeneficiariesPerClient()).isEqualTo(40);
		}

		@Test
		void aBooleanRowIsTheLiteralTextTrueOrFalse() {
			serviceConfig.setDepartmentSegregationEnabled(true);
			when(repository.findByKey("DEPARTMENT_SEGREGATION_ENABLED"))
					.thenReturn(Optional.of(setting("DEPARTMENT_SEGREGATION_ENABLED", " False ", true)));

			assertThat(service.isDepartmentSegregationEnabled()).isFalse();
		}

		@Test
		@DisplayName("a typo like 'ture' must not read as OFF — it falls back instead")
		void aNonBooleanValueFallsBackRatherThanReadingAsOff() {
			serviceConfig.setDepartmentSegregationEnabled(true);
			when(repository.findByKey("DEPARTMENT_SEGREGATION_ENABLED"))
					.thenReturn(Optional.of(setting("DEPARTMENT_SEGREGATION_ENABLED", "ture", true)));

			assertThat(service.isDepartmentSegregationEnabled()).isTrue();
		}

		@Test
		void airtimeCatalogueIsParsedFromJson() {
			when(repository.findByKey("AIRTIME_PRODUCTS")).thenReturn(Optional.of(setting("AIRTIME_PRODUCTS",
					"{\"NetOne\":[{\"displayName\":\"$1 bundle\",\"name\":\"BUNDLE_1\",\"price\":100}]}", true)));

			var catalogue = service.getAirtimeProducts();

			assertThat(catalogue).containsOnlyKeys("NetOne");
			assertThat(catalogue.get("NetOne")).hasSize(1);
			assertThat(catalogue.get("NetOne").get(0).getName()).isEqualTo("BUNDLE_1");
			assertThat(catalogue.get("NetOne").get(0).getPrice()).isEqualTo(100);
		}

		@Test
		@DisplayName("a catalogue of the wrong shape must not take airtime down")
		void aMalformedAirtimeCatalogueFallsBackToConfig() {
			var product = new ServiceConfig.AirtimeProduct();
			product.setName("CFG");
			product.setDisplayName("From config");
			product.setPrice(50);
			serviceConfig.setAirtimeProducts(Map.of("Econet", List.of(product)));
			when(repository.findByKey("AIRTIME_PRODUCTS"))
					.thenReturn(Optional.of(setting("AIRTIME_PRODUCTS", "[\"not\",\"a\",\"catalogue\"]", true)));

			assertThat(service.getAirtimeProducts()).containsOnlyKeys("Econet");
		}

		@Test
		void airtimeCatalogueFallsBackToConfigWhenUnset() {
			when(repository.findByKey("AIRTIME_PRODUCTS")).thenReturn(Optional.empty());

			assertThat(service.getAirtimeProducts()).isSameAs(serviceConfig.getAirtimeProducts());
		}
	}

	@Nested
	@DisplayName("save-time validation of known keys")
	class SaveTimeValidation {

		private SystemSetting existing(String key) {
			SystemSetting s = setting(key, "1", true);
			when(repository.findByKey(key)).thenReturn(Optional.of(s));
			return s;
		}

		@Test
		@DisplayName("a value the getter would only fall back from is refused when saved, not discovered later")
		void refusesANonNumericCap() {
			existing("MAX_BENEFICIARIES_PER_CLIENT");

			assertThatThrownBy(() -> service.update("MAX_BENEFICIARIES_PER_CLIENT", "abc", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("whole number");
			verify(repository, never()).save(any());
		}

		@Test
		void refusesAZeroCap() {
			existing("MAX_STATEMENT_DAYS");

			assertThatThrownBy(() -> service.update("MAX_STATEMENT_DAYS", "0", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("at least 1");
		}

		@Test
		void refusesANonBooleanSwitch() {
			existing("DEPARTMENT_SEGREGATION_ENABLED");

			assertThatThrownBy(() -> service.update("DEPARTMENT_SEGREGATION_ENABLED", "ture", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("true or false");
		}

		@Test
		void refusesAnAirtimeCatalogueWithAZeroPrice() {
			existing("AIRTIME_PRODUCTS");

			assertThatThrownBy(() -> service.update("AIRTIME_PRODUCTS",
					"{\"NetOne\":[{\"displayName\":\"Free\",\"name\":\"FREE\",\"price\":0}]}", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("price in cents");
		}

		@Test
		void refusesAnAirtimeCatalogueOfTheWrongShape() {
			existing("AIRTIME_PRODUCTS");

			assertThatThrownBy(() -> service.update("AIRTIME_PRODUCTS", "[1,2,3]", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("provider");
		}

		@Test
		void thePreExistingNumericKeysAreProtectedToo() {
			existing("INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT");

			assertThatThrownBy(() -> service.update("INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT", "-5", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("greater than zero");
		}

		@Test
		@DisplayName("a blank value means 'no override' and is always allowed")
		void allowsABlankValue() {
			SystemSetting s = existing("MAX_BENEFICIARIES_PER_CLIENT");
			when(repository.save(s)).thenReturn(s);

			service.update("MAX_BENEFICIARIES_PER_CLIENT", "", true);

			verify(repository).save(s);
		}

		@Test
		void aValidValueSaves() {
			SystemSetting s = existing("MAX_BENEFICIARIES_PER_CLIENT");
			when(repository.save(s)).thenReturn(s);

			service.update("MAX_BENEFICIARIES_PER_CLIENT", " 100 ", true);

			assertThat(s.getValue()).isEqualTo(" 100 ");
			verify(repository).save(s);
		}

		@Test
		void unknownKeysStayFreeForm() {
			SystemSetting s = existing("SOMETHING_ELSE");
			when(repository.save(s)).thenReturn(s);

			service.update("SOMETHING_ELSE", "anything goes", true);

			verify(repository).save(s);
		}

		@Test
		void creatingARowIsValidatedTheSameWay() {
			SystemSetting s = setting("MAX_USER_PENDING_ACTIONS", "-1", true);

			assertThatThrownBy(() -> service.post(s))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("at least 1");
			verify(repository, never()).save(any());
		}
	}

	@Nested
	@DisplayName("notification recipient lists")
	class RecipientLists {

		@Test
		@DisplayName("no rows → the config-server lists, so a deploy changes who is emailed not at all")
		void fallsBackToConfigServerListsWhenUnset() {
			serviceConfig.setPayrollReportRecipients(List.of("payroll@innbucks.co.zw"));
			serviceConfig.setPayrollReportCcRecipients(List.of("ops@innbucks.co.zw"));
			when(repository.findByKey(any())).thenReturn(Optional.empty());

			var recipients = service.getRecipients(RecipientList.PAYROLL_REPORT);

			assertThat(recipients.to()).containsExactly("payroll@innbucks.co.zw");
			assertThat(recipients.cc()).containsExactly("ops@innbucks.co.zw");
		}

		@Test
		void aRowOverridesItsOwnHalfOnly() {
			serviceConfig.setPayrollReportRecipients(List.of("payroll@innbucks.co.zw"));
			serviceConfig.setPayrollReportCcRecipients(List.of("ops@innbucks.co.zw"));
			when(repository.findByKey("PAYROLL_REPORT_RECIPIENTS"))
					.thenReturn(Optional.of(setting("PAYROLL_REPORT_RECIPIENTS",
							"a@innbucks.co.zw, b@innbucks.co.zw;\nc@innbucks.co.zw", true)));
			when(repository.findByKey("PAYROLL_REPORT_CC_RECIPIENTS")).thenReturn(Optional.empty());

			var recipients = service.getRecipients(RecipientList.PAYROLL_REPORT);

			assertThat(recipients.to()).containsExactly("a@innbucks.co.zw", "b@innbucks.co.zw", "c@innbucks.co.zw");
			assertThat(recipients.cc()).containsExactly("ops@innbucks.co.zw");
		}

		@Test
		@DisplayName("a bad address that got in anyway is skipped, not allowed to abort the whole email")
		void anInvalidAddressInAnExistingRowIsSkipped() {
			when(repository.findByKey("RTGS_REPORT_RECIPIENTS"))
					.thenReturn(Optional.of(setting("RTGS_REPORT_RECIPIENTS", "good@innbucks.co.zw, not-an-address", true)));
			when(repository.findByKey("RTGS_REPORT_CC_RECIPIENTS")).thenReturn(Optional.empty());

			assertThat(service.getRecipients(RecipientList.RTGS_REPORT).to()).containsExactly("good@innbucks.co.zw");
		}

		@Test
		void everyListHasAToAndACcKey() {
			when(repository.findByKey(any())).thenReturn(Optional.empty());
			for (var list : RecipientList.values()) {
				assertThat(list.key()).endsWith("_RECIPIENTS").doesNotEndWith("_CC_RECIPIENTS");
				assertThat(list.ccKey()).endsWith("_CC_RECIPIENTS");
				assertThat(service.getRecipients(list)).isNotNull();
			}
		}

		@Test
		@DisplayName("a typo is refused on the screen, not discovered when the report stops arriving")
		void savingAnInvalidAddressIsRefused() {
			SystemSetting s = setting("TRANSACTIONS_REPORT_RECIPIENTS", "recon@innbucks.co.zw", true);
			when(repository.findByKey("TRANSACTIONS_REPORT_RECIPIENTS")).thenReturn(Optional.of(s));

			assertThatThrownBy(() -> service.update("TRANSACTIONS_REPORT_RECIPIENTS",
					"recon@innbucks.co.zw, finance@innbucks", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("finance@innbucks")
					.hasMessageContaining("not a valid email address");
			verify(repository, never()).save(any());
		}

		@Test
		void savingADisplayNameFormIsRefused() {
			SystemSetting s = setting("TRANSACTIONS_REPORT_CC_RECIPIENTS", "", true);
			when(repository.findByKey("TRANSACTIONS_REPORT_CC_RECIPIENTS")).thenReturn(Optional.of(s));

			assertThatThrownBy(() -> service.update("TRANSACTIONS_REPORT_CC_RECIPIENTS",
					"Recon Team <recon@innbucks.co.zw>", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("not a valid email address");
		}

		@Test
		void savingOnlySeparatorsIsRefused() {
			SystemSetting s = setting("RTGS_REPORT_RECIPIENTS", "", true);
			when(repository.findByKey("RTGS_REPORT_RECIPIENTS")).thenReturn(Optional.of(s));

			assertThatThrownBy(() -> service.update("RTGS_REPORT_RECIPIENTS", " , ; ", true))
					.isInstanceOf(IllegalArgumentException.class)
					.hasMessageContaining("at least one email address");
		}

		@Test
		void savingAGoodListSucceeds() {
			SystemSetting s = setting("RTGS_REPORT_RECIPIENTS", "", true);
			when(repository.findByKey("RTGS_REPORT_RECIPIENTS")).thenReturn(Optional.of(s));
			when(repository.save(s)).thenReturn(s);

			service.update("RTGS_REPORT_RECIPIENTS", "a@innbucks.co.zw, b.c@innbucks.co.zw", true);

			verify(repository).save(s);
		}
	}
}
