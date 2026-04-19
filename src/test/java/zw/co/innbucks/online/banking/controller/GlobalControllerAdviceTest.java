package zw.co.innbucks.online.banking.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Controller;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.time.Duration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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

	@Controller
	static class Dummy {
		@GetMapping("/dummy")
		public String handle(Model model) {
			return "dummy-view";
		}
	}
}
