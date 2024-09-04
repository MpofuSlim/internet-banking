package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Credential;

import java.util.Optional;

public interface CredentialService extends JpaCrudService<Credential> {

	void incrementLoginAttempts(String username);

	void resetLoginAttempts(String username);

	void validateCredential(Credential credential);

	Optional<Credential> findByUsername(String username);

	Credential changeCredentialActiveStatus(String credentialId, boolean isActive);

	Credential unlockCredential(String credentialId);

}
