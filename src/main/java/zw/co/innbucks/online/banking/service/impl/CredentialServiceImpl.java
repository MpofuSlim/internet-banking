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
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.repository.CredentialRepository;
import zw.co.innbucks.online.banking.service.CredentialService;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
@Transactional
public class CredentialServiceImpl extends AbstractJpaCrudService<Credential> implements CredentialService {

	final   CredentialRepository  repository;
	final   BCryptPasswordEncoder bCryptPasswordEncoder;
	@Value("${console.auth.maxLoginAttempts:3}")
	private int                   maxLoginAttempts;

	public CredentialServiceImpl(CredentialRepository repository, BCryptPasswordEncoder bCryptPasswordEncoder) {

		this.repository = repository;
		this.bCryptPasswordEncoder = bCryptPasswordEncoder;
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

	@SneakyThrows
	@Override
	public void validateCredential(Credential credential) {

		Credential existingCredential = repository.findFirstByUsername(credential.getUsername());

		if (existingCredential != null) {
			throw new ValidationException(String.format("Credential with username: %s already exists",
					credential.getUsername()));
		}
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

		return repository.saveAndFlush(credential);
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

			if (credential.getLoginAttempts() >= maxLoginAttempts) {
				credential.setLocked(true);
				log.warn("Account locked for user {} after {} failed login attempts", username, maxLoginAttempts);
			}

			put(credential);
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
