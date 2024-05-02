package zw.co.innbucks.web.banking.service;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import zw.co.innbucks.web.banking.config.ServiceConfig;
import zw.co.innbucks.web.banking.domain.model.AuthToken;
import zw.co.innbucks.web.banking.domain.model.QueuedAction;
import zw.co.innbucks.web.banking.repository.TokenRepository;

import java.time.LocalDateTime;

import static zw.co.innbucks.core.util.Util.getRandomNumber;
import static zw.co.innbucks.core.util.Util.getRandomText;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class TokenServiceImpl implements TokenService {

	final ServiceConfig         serviceConfig;
	final TokenRepository       tokenRepository;
	final BCryptPasswordEncoder bCryptPasswordEncoder;

	@Override
	public void deleteExpiredToken(LocalDateTime dateTime) {

	}

	@Override
	public void invalidateToken(AuthToken deviceAuthToken) {

	}

	@Override
	public AuthToken generateAndSaveToken(QueuedAction queuedAction, int resendAttempts) {

		String clearToken = getRandomNumber(6);
		AuthToken authToken = AuthToken.builder()
				.actionId(queuedAction.getId())
				.userId(queuedAction.getCreatedBy())
				.token(bCryptPasswordEncoder.encode(clearToken))
				.reference(getRandomText(6))
				.expiryDate(LocalDateTime.now().plusMinutes(serviceConfig.getTokenExpiry()))
				.resendAttempts(resendAttempts)
				.build();

		if (serviceConfig.isLogClearToken()) {
			log.info("Queued Action Token details: actionId [{}], action [{}], token [{}], reference [{}]",
					queuedAction.getId(), queuedAction.getAction().toString(), clearToken, authToken.getReference());
			authToken.setClearToken(clearToken);
		}

		return tokenRepository.saveAndFlush(authToken);
	}

	@Override
	public AuthToken getAndValidateToken(String actionId, String userId, String reference) {

		return null;
	}
}
