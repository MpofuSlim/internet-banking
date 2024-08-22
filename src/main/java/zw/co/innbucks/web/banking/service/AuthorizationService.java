package zw.co.innbucks.web.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.dto.auth.ActionTokenRequestDto;
import zw.co.innbucks.web.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.web.banking.domain.dto.QueuedActionResponseDto;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;

public interface AuthorizationService {

	QueuedActionResponseDto initiateAction(QueuedAction actionRequest);

	QueuedActionResponseDto initiateActionApproval(QueuedAction actionRequest);

	QueuedActionResponseDto authorizeAction(ActionApprovalRequest request, QueuedAction queuedAction);

	QueuedActionResponseDto resendActionToken(ActionTokenRequestDto request);

	@Async
	void clearPendingAuthActions(String userId);
}
