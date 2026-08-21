package zw.co.innbucks.online.banking.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.OrderUtils;
import org.springframework.stereotype.Controller;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import zw.co.innbucks.core.advice.DefaultExceptionHandler;
import zw.co.innbucks.core.exception.ValidationException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalControllerAdviceTest {

	@Nested
	@DisplayName("@ModelAttribute wiring")
	class ModelAttribute {

		@Test
		void exposesSessionTimeoutMillisToAllControllers() throws Exception {
			GlobalControllerAdvice advice = new GlobalControllerAdvice();
			ReflectionTestUtils.setField(advice, "sessionTimeout", Duration.ofMinutes(15));

			MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new Dummy())
					.setControllerAdvice(advice)
					.build();

			mockMvc.perform(get("/dummy"))
					.andExpect(status().isOk())
					.andExpect(model().attribute("sessionTimeoutMillis", Duration.ofMinutes(15).toMillis()));
		}
	}

	@Nested
	@DisplayName("ValidationException override")
	class ValidationExceptions {

		@Test
		void returnsPlainTextBadRequestWithBareMessage() throws Exception {
			GlobalControllerAdvice advice = new GlobalControllerAdvice();
			ReflectionTestUtils.setField(advice, "sessionTimeout", Duration.ofMinutes(15));

			// Both advices registered, as in the real app — the response contract must stay
			// byte-identical to core's: a plain-text 400 carrying the bare message, which
			// helper.js getSafeErrorMessage passes through to the toast.
			MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new Failing())
					.setControllerAdvice(advice, new DefaultExceptionHandler())
					.build();

			mockMvc.perform(get("/failing"))
					.andExpect(status().isBadRequest())
					.andExpect(content().string("The token is invalid or expired, please try again."));
		}

		@Test
		void outranksCoreAdviceDeterministically() {
			// Between unordered advices, precedence is registration order — not something to bank
			// on. The explicit @Order is what guarantees the WARN-level handler here wins over
			// core's ERROR-level one.
			Integer localOrder = OrderUtils.getOrder(GlobalControllerAdvice.class);
			int coreOrder = OrderUtils.getOrder(DefaultExceptionHandler.class, Ordered.LOWEST_PRECEDENCE);

			assertThat(localOrder).isNotNull().isLessThan(coreOrder);
		}
	}

	@Controller
	static class Dummy {
		@GetMapping("/dummy")
		public String handle(Model model) {
			return "dummy-view";
		}
	}

	@Controller
	static class Failing {
		@GetMapping("/failing")
		public String handle() throws ValidationException {
			throw new ValidationException("The token is invalid or expired, please try again.");
		}
	}
}
