package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "auth_tokens",
		indexes = {
				@Index(name = "auth_token_index", columnList = "token"),
				@Index(name = "auth_token_user_id_index", columnList = "userId"),
				@Index(name = "auth_token_token_action_id_index", columnList = "actionId"),
				@Index(name = "auth_token_reference_index", columnList = "reference"),
				@Index(name = "auth_token_expiry_index", columnList = "expiryDate")
		})
@Where(clause = "deleted is null")
public class AuthToken extends AbstractEntity {

	private String               token;
	private String               userId;
	private String               actionId;
	private String               reference;
	private LocalDateTime        expiryDate;
	private String               clearToken;
	private int                  resendAttempts;
	private int                  verifyAttempts;
	@Enumerated(EnumType.STRING)
	private TokenDeliveryChannel deliveryChannel;

}
