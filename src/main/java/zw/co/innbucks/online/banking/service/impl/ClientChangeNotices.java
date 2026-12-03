package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessChangeDto;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.enums.Status;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.ClientNotice;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.util.ServiceUtils;

import java.util.List;
import java.util.Objects;

/**
 * Who is told what once a back office change to a client has been approved and applied.
 *
 * <p>Two steps, because the facts must be read before the change and the email must wait for after
 * it: {@link #prepare} reads the record as it stands (a deleted user, a removed account or a
 * replaced email cannot be read afterwards) and {@link #sendAfterCommit} sends only once the change
 * has committed. Neither step ever throws: a client email that cannot be worked out is logged, and
 * the change it describes still applies.
 *
 * <p>The switch has no default on purpose. A new {@code BackOfficeOperation} does not compile until
 * somebody decides here what its client is told — even if the answer is "nothing, because the
 * service it calls already sends its own email".
 */
@Slf4j
@Component
public class ClientChangeNotices {

	static final String SUBJECT = "InnBucks Online Banking Profile Updated";

	private final ObjectMapper             objectMapper;
	private final NotificationService      notificationService;
	private final ParticipantService       participantService;
	private final UserService              userService;
	private final ClientAccountService     clientAccountService;
	private final UserProfileAccessService profileAccessService;

	public ClientChangeNotices(ObjectMapper objectMapper, NotificationService notificationService,
	                           ParticipantService participantService, UserService userService,
	                           ClientAccountService clientAccountService,
	                           UserProfileAccessService profileAccessService) {

		this.objectMapper = objectMapper;
		this.notificationService = notificationService;
		this.participantService = participantService;
		this.userService = userService;
		this.clientAccountService = clientAccountService;
		this.profileAccessService = profileAccessService;
	}

	/**
	 * The emails this request's change should send, read from the records as they stand now. Call it
	 * BEFORE the change is applied. Empty when the client is told some other way, or when the facts
	 * cannot be read (logged, never thrown).
	 */
	public List<ClientNotice> prepare(BackOfficeChangeRequest request) {

		try {
			return notices(request).stream().filter(ClientNotice::hasRecipients).toList();
		} catch (Exception e) {
			log.warn("No client email for {} request {}: {}", request.getOperation(), request.getId(), e.getMessage());
			return List.of();
		}
	}

	/**
	 * Sends the notices once the surrounding transaction commits — or straight away when there is no
	 * transaction. A rollback sends nothing. Each address gets its own copy, so an old and a new
	 * address, or a user and their company, never see each other.
	 */
	public void sendAfterCommit(List<ClientNotice> notices) {

		if (notices == null || notices.isEmpty()) {
			return;
		}
		var due = List.copyOf(notices);
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

				@Override
				public void afterCommit() {

					send(due);
				}
			});
		} else {
			send(due);
		}
	}

	/** A company added from an onboarding file: there is no user yet, so this is the only email it gets. */
	public ClientNotice corporateRegistered(String name, String email, List<String> accountNumbers) {

		var notice = ClientNotice.to(name, "Your company has been registered for InnBucks online banking. Each of "
				+ "your users will receive their own email to set a password once they are added.", email);
		var accounts = accountNumbers == null ? List.<String>of() : accountNumbers;
		for (int i = 0; i < accounts.size(); i++) {
			notice = notice.with(accounts.size() == 1 ? "Account" : "Account " + (i + 1),
					ClientNotice.accountEnding(accounts.get(i)));
		}
		return notice;
	}

	private void send(List<ClientNotice> notices) {

		for (var notice : notices) {
			var body = ServiceUtils.getClientChangeEmailNotification(notice.name(), notice.headline(), notice.details());
			for (var recipient : notice.recipients()) {
				try {
					notificationService.sendEmail(new String[]{recipient}, SUBJECT, body, true);
				} catch (Exception e) {
					log.error("Client change email to {} could not be sent", recipient, e);
				}
			}
		}
	}

	@SneakyThrows
	private List<ClientNotice> notices(BackOfficeChangeRequest request) {

		return switch (request.getOperation()) {
			// The new user's own "Welcome" email (UserService.post) is their notice; each row of a file
			// gets the same one.
			case CREATE_INDIVIDUAL_CLIENT, BULK_ONBOARD_INDIVIDUALS -> List.of();
			// Sent per company by the file's handler, once that company's row has committed.
			case BULK_ONBOARD_CORPORATES -> List.of();
			case CREATE_CORPORATE_USER -> {
				var user = payload(request, UserDto.class);
				var client = client(request);
				yield List.of(toProfile(client, "A new user has been added to your online banking profile. They "
						+ "will receive their own email to set a password.")
						.with("Name", fullName(user.getFirstName(), user.getLastName()))
						.with("Username", user.getCredential() == null ? null : user.getCredential().getUsername()));
			}
			case LINK_CLIENT_ACCOUNT -> List.of(toProfile(client(request),
					"An account has been linked to your online banking profile.")
					.with("Account", ClientNotice.accountEnding(
							payload(request, ClientAccountDto.class).getAccountNumber())));
			case UNLINK_CLIENT_ACCOUNT -> List.of(toProfile(client(request),
					"An account has been removed from your online banking profile.")
					.with("Account", clientAccountService.getClientAccount(request.getClientId(), request.getTargetId())
							.map(account -> ClientNotice.accountEnding(account.getAccountNumber()))
							.orElse(null)));
			case CONFIGURE_APPROVAL_TIERS -> List.of(toProfile(client(request),
					"The approval tiers on your online banking profile (who approves payments, and up to what "
							+ "amounts) have been changed. Sign in to review them."));
			case UPDATE_CLIENT_DETAILS -> List.of(clientDetailsChanged(request));
			case CHANGE_CLIENT_STATUS -> {
				var client = client(request);
				var who = ParticipantType.INDIVIDUAL == client.getParticipantType() ? "You" : "Its users";
				yield List.of(toProfile(client, activating(request)
						? String.format("Your online banking profile has been reactivated. %s can sign in again.", who)
						: String.format("Your online banking profile has been deactivated. %s cannot sign in until it "
								+ "is reactivated.", who)));
			}
			case UPDATE_USER_DETAILS -> userDetailsChanged(request);
			case UPDATE_USER_PERMISSIONS -> List.of(toUser(clientUser(request), client(request),
					"Your online banking permissions have been changed. Sign in to see what you can now do."));
			case CHANGE_USER_STATUS -> List.of(toUser(clientUser(request), client(request),
					activating(request)
							? "Your online banking access has been reactivated. You can sign in again."
							: "Your online banking access has been deactivated. You cannot sign in until it is "
									+ "reactivated."));
			case DELETE_CORPORATE_USER -> {
				var user = clientUser(request);
				var client = client(request);
				yield List.of(
						toUser(user, client, "Your online banking access has been removed."),
						toProfile(client, "A user has been removed from your online banking profile.")
								.with("Name", fullName(user.getFirstName(), user.getLastName())));
			}
			case CONVERT_TO_INDIVIDUAL -> List.of(toProfile(client(request),
					"Your online banking profile has been changed from a company profile to an individual profile."));
			case DELETE_INDIVIDUAL_PROFILE -> List.of(toProfile(client(request),
					"Your InnBucks online banking profile has been closed. You can no longer sign in to it."));
			case GRANT_PROFILE_ACCESS -> {
				var change = payload(request, ProfileAccessChangeDto.class);
				var user = accessUser(change);
				var profile = participantService.findByIdAndValidate(change.getParticipantId());
				yield List.of(
						toUser(user, profile, "You have been given access to another online banking profile. You "
								+ "can switch to it after you sign in."),
						toProfile(profile, "Someone has been given access to your online banking profile.")
								.with("Name", fullName(user.getFirstName(), user.getLastName())));
			}
			case UPDATE_PROFILE_ACCESS_PERMISSIONS -> {
				var change = payload(request, ProfileAccessChangeDto.class);
				yield List.of(toUser(accessUser(change), link(change, request).getParticipantName(),
						"Your permissions on another online banking profile have been changed. Sign in to see "
								+ "what you can now do."));
			}
			case CHANGE_PROFILE_ACCESS_STATUS -> {
				var change = payload(request, ProfileAccessChangeDto.class);
				yield List.of(toUser(accessUser(change), link(change, request).getParticipantName(),
						Boolean.TRUE.equals(change.getActive())
								? "Your access to another online banking profile has been reactivated."
								: "Your access to another online banking profile has been deactivated."));
			}
			case REVOKE_PROFILE_ACCESS -> {
				var change = payload(request, ProfileAccessChangeDto.class);
				var user = accessUser(change);
				var link = link(change, request);
				var profile = participantService.findByIdAndValidate(link.getParticipantId());
				yield List.of(
						toUser(user, profile, "Your access to another online banking profile has been removed."),
						toProfile(profile, "A user's access to your online banking profile has been removed.")
								.with("Name", fullName(user.getFirstName(), user.getLastName())));
			}
		};
	}

	/**
	 * Only what a client would recognise is listed. A replaced address hears about it as well as the
	 * new one: that is how a client learns their profile was pointed somewhere else.
	 */
	@SneakyThrows
	private ClientNotice clientDetailsChanged(BackOfficeChangeRequest request) {

		var client = client(request);
		var change = payload(request, UpdateClientDetailsDto.class);
		var notice = toProfile(client, "The details on your online banking profile have been changed.");

		if (change.getName() != null && !Objects.equals(client.getName(), change.getName())) {
			notice = notice.with("Name", change.getName());
		}
		if (change.getEmail() != null && !Objects.equals(client.getEmail(), change.getEmail())) {
			notice = notice.with("Email", change.getEmail()).alsoTo(change.getEmail());
		}
		if (change.getAuthType() != null && change.getAuthType() != client.getAuthType()) {
			notice = notice.with("Payment approval type", capitalised(change.getAuthType().name()));
		}
		if (change.getTwoFactorAuthEnabled() != null
				&& change.getTwoFactorAuthEnabled() != client.isTwoFactorAuthEnabled()) {
			notice = notice.with("Confirmation codes for payments", change.getTwoFactorAuthEnabled() ? "On" : "Off");
		}
		return notice;
	}

	/**
	 * A username change already sends its own email (UserService), so it is not repeated here; when it
	 * is the only change, nothing more is sent.
	 */
	@SneakyThrows
	private List<ClientNotice> userDetailsChanged(BackOfficeChangeRequest request) {

		var user = clientUser(request);
		var change = payload(request, UpdateUserDetailsDto.class);
		var notice = toUser(user, client(request), "Your online banking details have been changed.");
		boolean changed = false;

		if (change.getFirstName() != null && !Objects.equals(user.getFirstName(), change.getFirstName())) {
			notice = notice.with("First name", change.getFirstName());
			changed = true;
		}
		if (change.getLastName() != null && !Objects.equals(user.getLastName(), change.getLastName())) {
			notice = notice.with("Last name", change.getLastName());
			changed = true;
		}
		if (change.getEmail() != null && !Objects.equals(user.getEmail(), change.getEmail())) {
			notice = notice.with("Email", change.getEmail()).alsoTo(change.getEmail());
			changed = true;
		}
		if (change.getMsisdn() != null && !sameNumber(user.getMsisdn(), change.getMsisdn())) {
			notice = notice.with("Mobile number", change.getMsisdn());
			changed = true;
		}
		return changed ? List.of(notice) : List.of();
	}

	private static ClientNotice toProfile(Participant profile, String headline) {

		return ClientNotice.to(profile.getName(), headline, profile.getEmail());
	}

	private static ClientNotice toUser(User user, Participant profile, String headline) {

		return toUser(user, profile.getName(), headline);
	}

	private static ClientNotice toUser(User user, String profileName, String headline) {

		return ClientNotice.to(user.getFirstName(), headline, user.getEmail()).with("Profile", profileName);
	}

	@SneakyThrows
	private Participant client(BackOfficeChangeRequest request) {

		return participantService.findByIdAndValidate(request.getClientId());
	}

	@SneakyThrows
	private User clientUser(BackOfficeChangeRequest request) {

		return userService.getClientUser(request.getClientId(), request.getTargetId())
				.orElseThrow(() -> new ValidationException("That user no longer belongs to this client"));
	}

	@SneakyThrows
	private User accessUser(ProfileAccessChangeDto change) {

		return userService.get(change.getUserId())
				.orElseThrow(() -> new ValidationException("The user whose access changed no longer exists"));
	}

	@SneakyThrows
	private ProfileAccessDto link(ProfileAccessChangeDto change, BackOfficeChangeRequest request) {

		return profileAccessService.getProfileAccess(change.getUserId()).stream()
				.filter(access -> Objects.equals(request.getTargetId(), access.getLinkId()))
				.findFirst()
				.orElseThrow(() -> new ValidationException("That profile access no longer exists"));
	}

	private boolean activating(BackOfficeChangeRequest request) {

		return Status.ACTIVE == payload(request, StatusUpdateDto.class).getStatus();
	}

	@SneakyThrows
	private <T> T payload(BackOfficeChangeRequest request, Class<T> type) {

		return objectMapper.readValue(request.getPayload(), type);
	}

	private static String fullName(String firstName, String lastName) {

		var name = String.format("%s %s", Objects.toString(firstName, ""), Objects.toString(lastName, "")).trim();
		return name.isEmpty() ? null : name;
	}

	/** "TIERED" reads as "Tiered". */
	private static String capitalised(String constant) {

		return constant.isEmpty() ? constant : constant.charAt(0) + constant.substring(1).toLowerCase(java.util.Locale.ROOT);
	}

	/** The service reformats a mobile number before saving, so compare the last nine digits, not the text. */
	private static boolean sameNumber(String saved, String typed) {

		return Objects.equals(lastNine(saved), lastNine(typed));
	}

	private static String lastNine(String number) {

		if (number == null) {
			return null;
		}
		var digits = number.replaceAll("\\D", "");
		return digits.length() <= 9 ? digits : digits.substring(digits.length() - 9);
	}
}
