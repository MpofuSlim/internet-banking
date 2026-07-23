package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Credential;

import java.util.Optional;

public interface CredentialService extends JpaCrudService<Credential> {

	void incrementLoginAttempts(String username);

	void resetLoginAttempts(String username);

	void validateCredential(Credential credential);

	// Case-insensitive, soft-delete-aware username-taken check — the same rule validateCredential
	// enforces on create, exposed on its own so callers can check availability BEFORE a create attempt.
	boolean isUsernameTaken(String username);

	Optional<Credential> findByUsername(String username);

	Credential changeCredentialActiveStatus(String credentialId, boolean isActive);

	Credential unlockCredential(String credentialId);

}
