package zw.co.innbucks.online.banking.controller;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Objects;

@Slf4j
@Controller
@RequestMapping(path = "/error")
public class CustomErrorController implements ErrorController {

	// All methods, not @GetMapping: the container's error dispatch re-uses the ORIGINAL request
	// method, so a failed DELETE/PUT/POST arrives here as DELETE/PUT/POST. A GET-only mapping
	// turns every such error into an empty 405 that hides the real status and message.
	@RequestMapping
	public String handleError(HttpServletRequest request) {

		Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);

		if (Objects.nonNull(status)) {
			int statusCode = Integer.parseInt(status.toString());

			if (statusCode == HttpStatus.NOT_FOUND.value()) {
				return "error/page-not-found";
			}
		}

		return "error/internal-server-error";
	}

	@GetMapping(value = "/access-denied")
	public String index() {

		return "error/access-denied";
	}
}
