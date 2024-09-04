package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.PasswordResetToken;

import java.time.LocalDateTime;

@Repository
public interface PasswordResetTokenRepository extends JpaCrudRepository<PasswordResetToken> {

	PasswordResetToken findFirstByTokenAndExpiryDateIsGreaterThanEqual(String token, LocalDateTime expiryDate);

}
