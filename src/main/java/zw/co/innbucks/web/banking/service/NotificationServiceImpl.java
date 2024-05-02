package zw.co.innbucks.web.banking.service;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import zw.co.innbucks.core.rest.client.MessengerClient;
import zw.co.innbucks.web.banking.config.ServiceConfig;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

	final   JavaMailSender  emailSender;
	final   ServiceConfig   serviceConfig;
	final   MessengerClient messengerClient;

	@Async
	@Override
	public void sendEmail(String destination, String subject, String message, boolean isHtml) {

		if (isHtml) {

			try {
				MimeMessage mimeMessage = emailSender.createMimeMessage();
				MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "utf-8");
				helper.setText(message, true);
				helper.setTo(destination);
				helper.setSubject(subject);
				helper.setFrom(serviceConfig.getNotificationSourceEmail());
				emailSender.send(mimeMessage);
			} catch (Exception exception) {
				log.error("Error sending notification", exception);
			}
		} else {
			SimpleMailMessage mailMessage = new SimpleMailMessage();
			mailMessage.setFrom(serviceConfig.getNotificationSourceEmail());
			mailMessage.setTo(destination);
			mailMessage.setSubject(subject);
			mailMessage.setText(message);
			emailSender.send(mailMessage);
		}

	}

	@Override
	public void sendActionNotification() {

		//todo implemenent logic
		//check if we need to send sms or email

	}
}
