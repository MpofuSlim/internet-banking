package zw.co.innbucks.online.banking.controller.api;

import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequestMapping(BASE_URI + "/session/")
public class SessionController {

	@PostMapping("keep-alive")
	public ResponseEntity<Void> refreshSession(HttpSession session) {

		session.setAttribute("lastAccessedTime", System.currentTimeMillis());
		return ResponseEntity.ok().build();
	}

}
