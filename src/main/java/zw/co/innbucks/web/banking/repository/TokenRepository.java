package zw.co.innbucks.web.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.model.AuthToken;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface TokenRepository extends JpaCrudRepository<AuthToken> {

	void deleteTokenByExpiryDateBefore(LocalDateTime localDateTime);

	AuthToken findFirstByActionIdAndReference(String actionId, String reference);

	Optional<AuthToken> findFirstByActionIdAndUserIdAndReference(String actionId, String userId, String reference);

}
