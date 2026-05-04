package zw.co.innbucks.online.banking.service.impl;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.NotificationService;

import java.io.ByteArrayInputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

	final JavaMailSender  emailSender;
	final ServiceConfig   serviceConfig;

	@Async
	@Override
	public void sendEmail(String[] destinations, String subject, String message, boolean isHtml) {

		if (isHtml) {

			try {
				MimeMessage mimeMessage = emailSender.createMimeMessage();
				MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "utf-8");
				helper.setText(message, true);
				helper.setTo(destinations);
				helper.setSubject(subject);
				helper.setFrom(serviceConfig.getNotificationSenderEmail(), serviceConfig.getNotificationSenderName());
				emailSender.send(mimeMessage);
			} catch (Exception exception) {
				log.error("Error sending notification", exception);
			}
		} else {
			SimpleMailMessage mailMessage = new SimpleMailMessage();
			mailMessage.setFrom(serviceConfig.getNotificationSenderEmail());
			mailMessage.setTo(destinations);
			mailMessage.setSubject(subject);
			mailMessage.setText(message);
			emailSender.send(mailMessage);
		}

	}

	@Async
	@Override
	public void sendEmail(String[] destinations, String[] ccDestinations, String subject, String message,
	                      boolean isHtml) {

		try {
			MimeMessage mimeMessage = emailSender.createMimeMessage();
			MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, "utf-8");
			helper.setText(message, true);
			helper.setTo(destinations);
			helper.setSubject(subject);

			if (ccDestinations.length > 0) {
				helper.setCc(ccDestinations);
			}

			helper.setFrom(serviceConfig.getNotificationSenderEmail(), serviceConfig.getNotificationSenderName());
			emailSender.send(mimeMessage);
		} catch (Exception exception) {
			log.error("Error sending notification", exception);
		}
	}

	@Async
	@Override
	public void sendEmail(String[] destinations, String[] ccDestinations, String[] bccDestinations,
	                      String subject, String message, ByteArrayInputStream attachmentData,
	                      String attachmentName) {

		try {
			MimeMessage mimeMessage = emailSender.createMimeMessage();
			MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "utf-8");
			helper.setText(message, true);
			helper.setTo(destinations);
			helper.setSubject(subject);

			if (ccDestinations.length > 0) {
				helper.setCc(ccDestinations);
			}

			if (bccDestinations.length > 0) {
				helper.setBcc(bccDestinations);
			}

			helper.setFrom(serviceConfig.getNotificationSenderEmail(), serviceConfig.getNotificationSenderName());
			helper.addAttachment(attachmentName, new ByteArrayResource(attachmentData.readAllBytes()));
			emailSender.send(mimeMessage);
		} catch (Exception exception) {
			log.error("Error sending notification", exception);
		}

	}
}
