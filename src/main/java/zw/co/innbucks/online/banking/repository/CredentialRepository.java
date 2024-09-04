package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.Credential;

@Repository
public interface CredentialRepository extends JpaCrudRepository<Credential> {

	Credential findFirstByUsernameAndActive(String username, boolean isActive);

	Credential findFirstByUsername(String username);
}
