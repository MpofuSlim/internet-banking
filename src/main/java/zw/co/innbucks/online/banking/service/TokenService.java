package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.model.AuthToken;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

import java.time.LocalDateTime;

public interface TokenService {

	void deleteExpiredToken(LocalDateTime asAtDateTime);

	void invalidateToken(AuthToken authToken);

	AuthToken generateAndSaveToken(QueuedAction queuedAction, TokenDeliveryChannel deliveryChannel,
	                               int resendAttempts);

	void verifyAndValidateActionToken(ActionApprovalRequest request);

	AuthToken getAndValidateToken(String actionId, String reference);


}
