package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.repository.CredentialRepository;
import zw.co.innbucks.online.banking.service.CredentialService;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

@Slf4j
@Service
@Transactional
public class CredentialServiceImpl extends AbstractJpaCrudService<Credential> implements CredentialService {

	private static final String RESOURCE_TYPE = "Credential";

	final   CredentialRepository  repository;
	final   BCryptPasswordEncoder bCryptPasswordEncoder;
	final   AuditEventPublisher   auditEventPublisher;
	@Value("${console.auth.maxLoginAttempts:3}")
	private int                   maxLoginAttempts;

	public CredentialServiceImpl(CredentialRepository repository, BCryptPasswordEncoder bCryptPasswordEncoder,
	                             AuditEventPublisher auditEventPublisher) {

		this.repository = repository;
		this.bCryptPasswordEncoder = bCryptPasswordEncoder;
		this.auditEventPublisher = auditEventPublisher;
	}

	@Override
	public Credential post(Credential credential) {

		validateCredential(credential);
		credential.setPassword(bCryptPasswordEncoder.encode(credential.getPassword()));
		return super.post(credential);
	}

	@Override
	public void delete(String id) {

		Credential credential = getAndValidateCredential(id);
		credential.setDeleted(LocalDateTime.now());

		if (!Objects.isNull(credential.getUser())) {
			credential.getUser().setDeleted(LocalDateTime.now());
		}

		super.post(credential);
	}

	// Username format: 5-25 chars, must start and end with alphanumeric, allows underscores and dots in middle
	private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9_.]*[a-zA-Z0-9]$");
	private static final int USERNAME_MIN_LENGTH = 5;
	private static final int USERNAME_MAX_LENGTH = 25;

	@SneakyThrows
	@Override
	public void validateCredential(Credential credential) {
		String username = credential.getUsername();

		// Validate username is not blank
		if (username == null || username.trim().isEmpty()) {
			throw new ValidationException("Username is required");
		}

		username = username.trim();

		// Validate username length
		if (username.length() < USERNAME_MIN_LENGTH || username.length() > USERNAME_MAX_LENGTH) {
			throw new ValidationException("Username must be between 5 and 25 characters");
		}

		// Validate username format
		if (!USERNAME_PATTERN.matcher(username).matches()) {
			throw new ValidationException("Username must start and end with a letter or number, and can only contain letters, numbers, underscores and dots");
		}

		// Validate username uniqueness (case-insensitive)
		Credential existingCredential = repository.findFirstByUsernameIgnoreCase(username);
		if (existingCredential != null) {
			throw new ValidationException("Username already exists");
		}
	}

	@Override
	public boolean isUsernameTaken(String username) {

		// A blank username is never "taken" — format is validated elsewhere; here we only answer availability.
		if (username == null || username.trim().isEmpty()) {
			return false;
		}
		return repository.findFirstByUsernameIgnoreCase(username.trim()) != null;
	}

	@Override
	@Cacheable(value = "credentialCache")
	public Optional<Credential> findByUsername(String username) {

		Credential credential = repository.findFirstByUsernameAndActive(username, true);
		return credential != null ? Optional.of(credential) : Optional.empty();
	}

	@Override
	public Credential changeCredentialActiveStatus(String credentialId, boolean isActive) {

		Credential credential = getAndValidateCredential(credentialId);
		credential.setActive(isActive);

		return repository.saveAndFlush(credential);

	}

	@Override
	public Credential unlockCredential(String credentialId) {

		Credential credential = getAndValidateCredential(credentialId);
		credential.setLocked(false);
		credential.setActive(true);
		credential.setLoginAttempts(0);

		var unlocked = repository.saveAndFlush(credential);

		// The publisher stamps WHO did the unlocking from the security context; the record names WHOSE
		// account it was, which is not the same person.
		var event = AuditEvent.builder()
				.action(AuditAction.ACCOUNT_UNLOCKED)
				.result(AuditResult.SUCCESS)
				.resourceType(RESOURCE_TYPE)
				.resourceId(credentialId)
				.build();
		event.with("unlockedUsername", credential.getUsername());
		auditEventPublisher.publish(event);

		return unlocked;
	}

	@SneakyThrows
	private Credential getAndValidateCredential(String credentialId) {

		Optional<Credential> credentialOptional = repository.findById(credentialId);

		if (!credentialOptional.isPresent()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND,
					String.format("Failed to locate requested resource with id: %s", credentialId));
		}

		return credentialOptional.get();

	}


	@Override
	public void incrementLoginAttempts(String username) {

		Credential credential = repository.findFirstByUsername(username);

		// Note: Timing normalization for non-existent users is handled in UserService.loadUserByUsername()
		// This method is called after authentication fails, so timing leak would have already been prevented
		if (!Objects.isNull(credential)) {
			credential.setLoginAttempts(credential.getLoginAttempts() + 1);

			boolean justLocked = !credential.isLocked() && credential.getLoginAttempts() >= maxLoginAttempts;

			if (justLocked) {
				credential.setLocked(true);
				log.warn("Account locked for user {} after {} failed login attempts", username, maxLoginAttempts);
			}

			put(credential);

			// Only on the transition into locked — an already-locked account failing again is a
			// LOGIN_FAILED, not a fresh lockout, and would otherwise spam one record per attempt.
			if (justLocked) {
				var event = AuditEvent.builder()
						.action(AuditAction.ACCOUNT_LOCKED)
						.result(AuditResult.SUCCESS)
						.username(username)
						.resourceType(RESOURCE_TYPE)
						.resourceId(credential.getId())
						.build();
				event.with("attemptCount", credential.getLoginAttempts());
				auditEventPublisher.publish(event);
			}
		}
	}

	@Override
	public void resetLoginAttempts(String username) {

		Credential credential = repository.findFirstByUsername(username);

		if (!Objects.isNull(credential)) {
			credential.setLastLogin(LocalDateTime.now());
			credential.setLoginAttempts(0);
			credential.setLocked(false);
			put(credential);
		}
	}

	@Override
	public JpaCrudRepository<Credential> getRepository() {

		return repository;
	}
}
