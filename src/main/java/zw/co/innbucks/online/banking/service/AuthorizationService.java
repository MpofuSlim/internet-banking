package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;

public interface AuthorizationService {

	ActionResponseDto initiateAction(QueuedAction actionRequest);

	ActionResponseDto initiateActionApproval(QueuedAction actionRequest);

	ActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction);

	ActionResponseDto resendActionToken(ActionTokenRequestDto request, boolean userAlternativeDeliveryChannel);

	@Async
	void clearPendingAuthActions(String userId);
}
