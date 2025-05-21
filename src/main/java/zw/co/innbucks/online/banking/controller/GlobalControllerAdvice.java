package zw.co.innbucks.online.banking.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import java.time.Duration;

@ControllerAdvice
public class GlobalControllerAdvice {

	@Value("${server.servlet.session.timeout}")
	private Duration sessionTimeout;

	@ModelAttribute
	public void addAttributes(Model model) {
		model.addAttribute("sessionTimeoutSeconds", sessionTimeout.toMillis());
	}

}
