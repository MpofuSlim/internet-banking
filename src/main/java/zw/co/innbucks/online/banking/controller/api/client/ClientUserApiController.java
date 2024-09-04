package zw.co.innbucks.online.banking.controller.api.client;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.service.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/user")
public class ClientUserApiController {

	protected final UserService userService;

	@PostMapping(value = "/acceptTerms")
	ResponseEntity<Object> acceptTerms() {

		userService.acceptTerms(WebUtil.getParticipantId(), WebUtil.getUserId());
		return ResponseEntity.ok().build();
	}


}
