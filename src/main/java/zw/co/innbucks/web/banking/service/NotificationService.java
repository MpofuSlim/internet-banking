package zw.co.innbucks.web.banking.service;

import org.springframework.scheduling.annotation.Async;

public interface NotificationService {

	@Async
	void sendEmail(String destination, String subject, String message, boolean isHtml);

	void sendActionNotification();
}
