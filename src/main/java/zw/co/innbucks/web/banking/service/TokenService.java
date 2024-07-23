package zw.co.innbucks.web.banking.service;

import zw.co.innbucks.web.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.web.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.web.banking.domain.model.AuthToken;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;

import java.time.LocalDateTime;

public interface TokenService {

	void deleteExpiredToken(LocalDateTime dateTime);

	void invalidateToken(AuthToken authToken);

	AuthToken generateAndSaveToken(QueuedAction queuedAction, TokenDeliveryChannel deliveryChannel,
	                               int resendAttempts);

	void verifyAndValidateActionToken(ActionApprovalRequest request);

	AuthToken getAndValidateToken(String actionId, String reference);


}
