package zw.co.innbucks.web.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.web.banking.domain.model.AuthToken;

import java.time.LocalDateTime;

@Repository
public interface TokenRepository extends JpaCrudRepository<AuthToken> {

	void deleteTokenByExpiryDateBefore(LocalDateTime localDateTime);

	AuthToken findFirstByActionIdAndUserIdAndReference(String actionId, String userid, String reference);

}
