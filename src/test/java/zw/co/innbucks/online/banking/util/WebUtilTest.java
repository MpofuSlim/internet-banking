package zw.co.innbucks.online.banking.util;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class WebUtilTest {

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
		RequestContextHolder.resetRequestAttributes();
	}

	@Nested
	@DisplayName("getDeviceDetails()")
	class GetDeviceDetails {

		@Test
		@DisplayName("a request with no User-Agent reads as Unknown — it used to NPE inside the login listener")
		void requestWithoutAUserAgentIsUnknown() {
			RequestContextHolder.setRequestAttributes(
					new ServletRequestAttributes(new MockHttpServletRequest()));

			assertThat(WebUtil.getDeviceDetails()).isEqualTo("Unknown");
		}

		@Test
		@DisplayName("a real User-Agent is parsed into browser and OS")
		void parsesARealUserAgent() {
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.addHeader("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
					+ "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
			RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

			assertThat(WebUtil.getDeviceDetails()).contains("Chrome").contains("Windows");
		}

		@Test
		@DisplayName("no request at all reads as Unknown")
		void noRequestIsUnknown() {
			assertThat(WebUtil.getDeviceDetails()).isEqualTo("Unknown");
		}

		@Test
		@DisplayName("a stored User-Agent string is humanised without touching the request — audit runs off-thread")
		void parsesAStoredUserAgentString() {
			// The audit trail humanises a device from the STORED header, on a thread with no bound request.
			String stored = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
					+ "(KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36";

			assertThat(WebUtil.getDeviceDetails(stored)).contains("Chrome").contains("Windows");
		}

		@Test
		@DisplayName("a null or blank stored User-Agent reads as Unknown, never NPEs")
		void blankStoredUserAgentIsUnknown() {
			assertThat(WebUtil.getDeviceDetails((String) null)).isEqualTo("Unknown");
			assertThat(WebUtil.getDeviceDetails("")).isEqualTo("Unknown");
		}
	}

	@Nested
	@DisplayName("hasPermission(String)")
	class HasPermissionString {

		@Test
		void returnsTrueWhenUserHoldsPermission() {
			MockSecurityContext.setDefaultUser();
			assertThat(WebUtil.hasPermission(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name())).isTrue();
		}

		@Test
		void returnsFalseWhenPermissionMissing() {
			MockSecurityContext.setDefaultUser();
			assertThat(WebUtil.hasPermission(SystemPermission.ROLE_ADMIN.name())).isFalse();
		}

		@Test
		void nullPermissionReturnsFalse() {
			MockSecurityContext.setDefaultUser();
			assertThat(WebUtil.hasPermission((String) null)).isFalse();
		}

		@Test
		void noUserReturnsFalse() {
			assertThat(WebUtil.hasPermission("ROLE_ADMIN")).isFalse();
		}
	}

	@Nested
	@DisplayName("hasPermission(SystemPermission, Set<Permission>)")
	class HasPermissionSet {

		@Test
		void permissionPresentReturnsTrue() {
			Set<Permission> perms = TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
			assertThat(WebUtil.hasPermission(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION, perms)).isTrue();
		}

		@Test
		void permissionAbsentReturnsFalse() {
			Set<Permission> perms = TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT);
			assertThat(WebUtil.hasPermission(SystemPermission.ROLE_ADMIN, perms)).isFalse();
		}

		@Test
		void emptyAuthoritiesReturnsFalse() {
			assertThat(WebUtil.hasPermission(SystemPermission.ROLE_ADMIN, Collections.emptySet())).isFalse();
		}

		@Test
		void nullPermissionReturnsFalse() {
			Set<Permission> perms = TestFixtures.permissionSet(SystemPermission.ROLE_CLIENT);
			assertThat(WebUtil.hasPermission((SystemPermission) null, perms)).isFalse();
		}
	}

	@Nested
	@DisplayName("getCurrentUser()")
	class CurrentUser {

		@Test
		void returnsUserWhenAuthenticated() {
			AuthenticatedUser expected = MockSecurityContext.setDefaultUser();
			assertThat(WebUtil.getCurrentUser()).isSameAs(expected);
		}

		@Test
		void returnsNullWhenNotAuthenticated() {
			assertThat(WebUtil.getCurrentUser()).isNull();
		}
	}

	@Nested
	@DisplayName("user accessor helpers")
	class UserAccessors {

		@Test
		void accessorsReturnEmptyStringWhenNoUser() {
			assertThat(WebUtil.getUserId()).isEmpty();
			assertThat(WebUtil.getFirstName()).isEmpty();
			assertThat(WebUtil.getUserFullName()).isEmpty();
			assertThat(WebUtil.getParticipantId()).isEmpty();
			assertThat(WebUtil.getParticipantName()).isEmpty();
		}

		@Test
		void accessorsReturnValuesFromCurrentUser() {
			MockSecurityContext.setDefaultUser();
			assertThat(WebUtil.getUserId()).isEqualTo(TestFixtures.USER_ID);
			assertThat(WebUtil.getFirstName()).isEqualTo("John");
			assertThat(WebUtil.getUserFullName()).isEqualTo("John Smith");
			assertThat(WebUtil.getParticipantId()).isEqualTo(TestFixtures.PARTICIPANT_ID);
			assertThat(WebUtil.getParticipantName()).isEqualTo("Acme Corp");
		}
	}

	@Nested
	@DisplayName("getPermissions()")
	class GetPermissions {

		@Test
		void returnsEmptyWhenNoUser() {
			assertThat(WebUtil.getPermissions()).isEmpty();
		}

		@Test
		void returnsAuthorityNames() {
			MockSecurityContext.setDefaultUser();
			assertThat(WebUtil.getPermissions())
					.contains(SystemPermission.ROLE_CLIENT.name(),
							SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());
		}
	}

	@Nested
	@DisplayName("getDisplayText()")
	class GetDisplayText {

		@Test
		void replacesUnderscoresAndCapitalises() {
			assertThat(WebUtil.getDisplayText("PARTIALLY_APPROVED")).isEqualTo("Partially Approved");
		}

		@Test
		void keepsKnownAcronymsUppercase() {
			// RTGS and ZIPIT are acronyms — capitalizeFully would mangle them to "Rtgs"/"Zipit"
			assertThat(WebUtil.getDisplayText("ZIPIT TRANSFER")).isEqualTo("ZIPIT Transfer");
			assertThat(WebUtil.getDisplayText("RTGS TRANSFER")).isEqualTo("RTGS Transfer");
			// The OTP subject for a tax-account nomination reads "ZIMRA Registration", not "Zimra".
			assertThat(WebUtil.getDisplayText("ZIMRA_REGISTRATION")).isEqualTo("ZIMRA Registration");
		}

		@Test
		void nullReturnsPlaceholder() {
			assertThat(WebUtil.getDisplayText(null)).isEqualTo("- - -");
		}

		@Test
		void emptyStringReturnsPlaceholder() {
			assertThat(WebUtil.getDisplayText("")).isEqualTo("- - -");
		}
	}

	@Nested
	@DisplayName("formatAmount()")
	class FormatAmount {

		@Test
		void positiveAmountAddsThousandSeparators() {
			assertThat(WebUtil.formatAmount(new BigDecimal("1234567.89"), "ZWG"))
					.isEqualTo("ZWG 1,234,567.89");
		}

		@Test
		void negativeAmountWrappedInParens() {
			assertThat(WebUtil.formatAmount(new BigDecimal("-250.50"), "USD"))
					.isEqualTo("(-USD 250.50)");
		}

		@Test
		void blankCurrencyDefaultsToDollar() {
			assertThat(WebUtil.formatAmount(new BigDecimal("100"), ""))
					.isEqualTo("$100.00");
		}

		@Test
		void nullReturnsPlaceholder() {
			assertThat(WebUtil.formatAmount(null, "USD")).isEqualTo("- - -");
		}
	}

	@Nested
	@DisplayName("formatStatementAmount()")
	class FormatStatementAmount {

		@Test
		void positiveAmount() {
			assertThat(WebUtil.formatStatementAmount(new BigDecimal("1000.5")))
					.isEqualTo("1,000.50");
		}

		@Test
		void negativeAmount() {
			assertThat(WebUtil.formatStatementAmount(new BigDecimal("-75")))
					.isEqualTo("(-75.00)");
		}

		@Test
		void nullReturnsEmpty() {
			assertThat(WebUtil.formatStatementAmount(null)).isEmpty();
		}
	}

	@Nested
	@DisplayName("getClientIpAddress()")
	class ClientIp {

		@Test
		void returnsUnknownWhenNoRequest() {
			assertThat(WebUtil.getClientIpAddress()).isEqualTo("Unknown");
		}

		@Test
		void prefersCloudFlareHeaderWhenValid() {
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.addHeader("CF-Connecting-IP", "203.0.113.5");
			request.addHeader("X-Forwarded-For", "198.51.100.1");
			request.setRemoteAddr("127.0.0.1");
			RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

			assertThat(WebUtil.getClientIpAddress()).isEqualTo("203.0.113.5");
		}

		@Test
		void fallsBackToXForwardedForRightmost() {
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.addHeader("X-Forwarded-For", "203.0.113.5, 198.51.100.1");
			request.setRemoteAddr("10.0.0.1");
			RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

			assertThat(WebUtil.getClientIpAddress()).isEqualTo("198.51.100.1");
		}

		@Test
		void fallsBackToRemoteAddr() {
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.setRemoteAddr("198.51.100.7");
			RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

			assertThat(WebUtil.getClientIpAddress()).isEqualTo("198.51.100.7");
		}

		@Test
		void invalidIpReturnsUnknown() {
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.addHeader("CF-Connecting-IP", "not-an-ip");
			request.setRemoteAddr("also-not-an-ip");
			RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

			assertThat(WebUtil.getClientIpAddress()).isEqualTo("Unknown");
		}

		@Test
		void nullRemoteAddrReturnsUnknownWithoutThrowing() {
			MockHttpServletRequest request = new MockHttpServletRequest();
			request.setRemoteAddr(null);
			RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

			assertThat(WebUtil.getClientIpAddress()).isEqualTo("Unknown");
		}
	}

	@Nested
	@DisplayName("getUserAgent(request)")
	class UserAgent {

		@Test
		void readsUserAgentHeader() {
			HttpServletRequest request = Mockito.mock(HttpServletRequest.class);
			Mockito.when(request.getHeader("User-Agent")).thenReturn("test-agent");
			assertThat(WebUtil.getUserAgent(request)).isEqualTo("test-agent");
		}
	}

	/** Rates are stored to four decimals; a page must not read "12.0000% p.a.". */
	@Nested
	@DisplayName("formatRate")
	class FormatRate {

		@Test
		void keepsTwoDecimalsAndDropsTheStoredPadding() {
			assertThat(WebUtil.formatRate(new BigDecimal("12.0000"))).isEqualTo("12.00");
			assertThat(WebUtil.formatRate(new BigDecimal("2.5000"))).isEqualTo("2.50");
			assertThat(WebUtil.formatRate(new BigDecimal("100"))).isEqualTo("100.00");
		}

		@Test
		void keepsPrecisionBeyondTwoDecimals() {
			assertThat(WebUtil.formatRate(new BigDecimal("12.3750"))).isEqualTo("12.375");
			assertThat(WebUtil.formatRate(new BigDecimal("4.4726"))).isEqualTo("4.4726");
		}

		@Test
		void nullStaysNull() {
			assertThat(WebUtil.formatRate(null)).isNull();
		}
	}
}
