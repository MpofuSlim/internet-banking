package zw.co.innbucks.online.banking.config;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Runs {@link SecurityConfig#csrfPolicy()} through a real Spring Security filter chain — the full
 * SecurityConfig needs config server and Hazelcast to boot, but the CSRF decision is this one
 * customizer, so a minimal chain around it exercises the same CsrfConfigurer production does.
 * Every request here carries NO CSRF token: the reset submit must get through, everything else
 * must still be refused.
 */
@SpringJUnitWebConfig(CsrfPolicyTest.Config.class)
class CsrfPolicyTest {

	@Autowired
	WebApplicationContext context;

	MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup(context)
				.addFilters(context.getBean("springSecurityFilterChain", Filter.class))
				.build();
	}

	@Test
	void passwordResetSubmitNeedsNoCsrfToken() throws Exception {
		mockMvc.perform(post("/api/auth/change-password")).andExpect(status().isOk());
	}

	@Test
	void everyOtherStateChangeStillNeedsTheCsrfToken() throws Exception {
		mockMvc.perform(post("/api/user/change-password")).andExpect(status().isForbidden());
		mockMvc.perform(post("/api/auth/other")).andExpect(status().isForbidden());
		mockMvc.perform(post("/api/auth/change-password/extra")).andExpect(status().isForbidden());
		mockMvc.perform(put("/api/auth/change-password")).andExpect(status().isForbidden());
		mockMvc.perform(post("/auth/login")).andExpect(status().isForbidden());
	}

	@Test
	void safeMethodsAreUnaffected() throws Exception {
		mockMvc.perform(get("/api/user/change-password")).andExpect(status().isOk());
	}

	@Configuration
	@EnableWebMvc
	@EnableWebSecurity
	static class Config {

		@Bean
		SecurityFilterChain chain(HttpSecurity http) throws Exception {
			return http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
					.csrf(SecurityConfig.csrfPolicy())
					.build();
		}

		@Bean
		EchoController echoController() {
			return new EchoController();
		}
	}

	@RestController
	static class EchoController {

		@RequestMapping("/**")
		String echo() {
			return "ok";
		}
	}
}
