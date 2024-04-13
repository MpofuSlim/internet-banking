package zw.co.innbucks.web.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.model.Credential;

@Repository
public interface CredentialRepository extends JpaCrudRepository<Credential> {

	Credential findFirstByUsernameAndActive(String username, boolean isActive);

	Credential findFirstByUsername(String username);
}
