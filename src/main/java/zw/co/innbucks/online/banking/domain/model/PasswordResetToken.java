package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "password_reset_tokens",
		indexes = {
				@Index(name = "password_reset_token_index", columnList = "token"),
				@Index(name = "password_reset_user_id_index", columnList = "userId"),
		})
@Where(clause = "deleted is null")
public class PasswordResetToken extends AbstractEntity {

	private String        userId;
	private String        token;
	private LocalDateTime expiryDate;

}
