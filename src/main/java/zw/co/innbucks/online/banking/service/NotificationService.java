package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;

import java.io.ByteArrayInputStream;

public interface NotificationService {

	@Async
	void sendEmail(String[] destinations, String subject, String message, boolean isHtml);

	@Async
	void sendEmail(String[] destinations, String[] ccDestinations, String subject, String message, boolean isHtml);

	@Async
	void sendEmail(String[] destinations, String[] ccDestinations, String[] bccDestinations, String subject,
	               String message, ByteArrayInputStream attachmentData, String attachmentName);
}
