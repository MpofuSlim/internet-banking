package zw.co.innbucks.online.banking.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang.WordUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthenticatedUser implements UserDetails {

	private String                       id;
	private String                       clientIpAddress;
	private String                       userAgent;
	private LocalDateTime                created;
	private String                       firstName;
	private String                       lastName;
	private String                       email;
	private String                       msisdn;
	private String                       password;
	private String                       username;
	// The ACTIVE profile. For a single-profile user this never changes; for a multi-profile user it is
	// whatever they last switched into, and it is what every downstream scope (accounts, transactions,
	// approvals, mandate, audit) reads. Switching re-issues the principal rather than mutating this alone,
	// because the AUTHORITIES must move with it.
	private String                       participantId;
	private String                       participantName;
	// The profile on the user's own record — where they always land at login, and the one profile whose
	// mandate comes from User.permissions rather than a link. Lets the switcher badge "Home" and lets a
	// switch back home rebuild authorities from the user row instead of hunting for a link that isn't there.
	private String                       homeParticipantId;
	// Department context carried on the principal so filtering, tagging and segregation
	// avoid a DB lookup per request. Null for cross-department / non-back-office users.
	private String                       groupId;
	private String                       groupName;
	private boolean                      isAccountNonExpired;
	private boolean                      isAccountNonLocked;
	private boolean                      isTwoFactorAuthEnabled;
	private boolean                      isEnabled;
	private boolean                      isTermsAccepted;
	private LocalDateTime                termsAcceptedDate;
	private boolean                      isCredentialsNonExpired;
	private boolean                      invoiceDiscountingSupplierEnabled;
	private List<SimpleGrantedAuthority> authorities;
	private TokenDeliveryChannel         preferedTokenDeliveryChannel;

	public String getFullName() {

		StringBuilder fullName = new StringBuilder();

		if (StringUtils.hasText(firstName)) {
			fullName.append(StringUtils.capitalize(firstName));
		}

		if (StringUtils.hasText(lastName)) {

			if (StringUtils.hasText(fullName.toString())) {
				fullName.append(" ");
			}

			fullName.append(StringUtils.capitalize(lastName));
		}

		return fullName.toString();
	}

	public String getInitials() {

		return WordUtils.initials(String.format("%s %s", WordUtils.capitalizeFully(firstName),
				WordUtils.capitalizeFully(lastName)));
	}
}
