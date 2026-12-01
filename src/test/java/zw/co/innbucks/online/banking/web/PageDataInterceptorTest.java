package zw.co.innbucks.online.banking.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.json.MappingJackson2JsonView;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

// A staff page asked for as JSON answers with the data its own controller put together, from the same address.
// The admin portal reads every back-office screen this way, so what it shows is decided by the same code.
class PageDataInterceptorTest {

	/** A real entity of this application, carrying exactly what must never leave it: a password hash. */
	private static zw.co.innbucks.online.banking.domain.model.Credential someEntity() {
		var credential = new zw.co.innbucks.online.banking.domain.model.Credential();
		credential.setUsername("jsmith");
		credential.setPassword("$2a$12$secret");
		return credential;
	}

	record SomeDto(String name) {
	}

	private final ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
	private final PageDataInterceptor interceptor = new PageDataInterceptor(json);

	private static MockHttpServletRequest asking(String accept) {
		var request = new MockHttpServletRequest("GET", "/back-office/clients/corporates/c-1");
		if (accept != null) {
			request.addHeader("Accept", accept);
		}
		return request;
	}

	private static ModelAndView page() {
		var page = new ModelAndView("backoffice/client/corporate-overview");
		page.addObject("client", new SomeDto("Acme"));
		page.addObject("today", LocalDate.of(2026, 12, 1));
		page.addObject("canExport", true);
		return page;
	}

	private String rendered(ModelAndView page) throws Exception {
		var response = new MockHttpServletResponse();
		page.getView().render(page.getModel(), asking("application/json"), response);
		return response.getContentAsString();
	}

	@Test
	void aPageAskedForAsJsonAnswersWithItsData() throws Exception {
		var page = page();

		interceptor.postHandle(asking("application/json"), new MockHttpServletResponse(), null, page);

		assertThat(page.getView()).isInstanceOf(MappingJackson2JsonView.class);
		assertThat(rendered(page)).contains("\"client\":{\"name\":\"Acme\"}").contains("\"canExport\":true")
				.contains("\"today\"");
	}

	// A browser asks for HTML first; it gets the page exactly as before.
	@Test
	void aBrowserStillGetsThePage() {
		for (String accept : new String[]{null, "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
				"*/*", "application/json;q=0.5,text/html"}) {
			var page = page();

			interceptor.postHandle(asking(accept), new MockHttpServletResponse(), null, page);

			assertThat(page.getView()).as(String.valueOf(accept)).isNull();
			assertThat(page.getViewName()).isEqualTo("backoffice/client/corporate-overview");
		}
	}

	@Test
	void aControllerThatRedirectsStillRedirects() {
		var page = new ModelAndView("redirect:/back-office/clients/corporates");

		interceptor.postHandle(asking("application/json"), new MockHttpServletResponse(), null, page);

		assertThat(page.getViewName()).isEqualTo("redirect:/back-office/clients/corporates");
		assertThat(page.getView()).isNull();
	}

	@Test
	void aResponseThatIsNotAPageIsLeftAlone() {
		interceptor.postHandle(asking("application/json"), new MockHttpServletResponse(), null, null);
	}

	// An entity can carry what the template chose not to show — a password hash, for one. It is never written
	// out, and the reply says it was left out, so its absence is not silent.
	@Test
	void anEntityIsNeverWrittenOutAndItsAbsenceIsNamed() throws Exception {
		var page = page();
		page.addObject("participant", someEntity());
		page.addObject("allRoles", List.of(someEntity()));
		page.addObject("byId", Map.of("x", someEntity()));
		page.addObject("maybe", Optional.of(someEntity()));

		interceptor.postHandle(asking("application/json"), new MockHttpServletResponse(), null, page);
		var body = rendered(page);

		assertThat(body).doesNotContain("password").doesNotContain("secret").doesNotContain("jsmith")
				.contains("\"_omitted\":[\"allRoles\",\"byId\",\"maybe\",\"participant\"]")
				.contains("\"client\":{\"name\":\"Acme\"}");
	}

	@Test
	void formBindingDetailsAreNotPageData() throws Exception {
		var page = page();
		page.addObject("org.springframework.validation.BindingResult.client",
				new BeanPropertyBindingResult(new SomeDto("Acme"), "client"));

		interceptor.postHandle(asking("application/json"), new MockHttpServletResponse(), null, page);

		assertThat(rendered(page)).doesNotContain("org.springframework").doesNotContain("_omitted");
	}

	@Test
	void plainValuesAndDtosAreNotEntities() {
		assertThat(PageDataInterceptor.isOrHoldsAnEntity(null)).isFalse();
		assertThat(PageDataInterceptor.isOrHoldsAnEntity("text")).isFalse();
		assertThat(PageDataInterceptor.isOrHoldsAnEntity(new SomeDto("x"))).isFalse();
		assertThat(PageDataInterceptor.isOrHoldsAnEntity(List.of(new SomeDto("x")))).isFalse();
		assertThat(PageDataInterceptor.isOrHoldsAnEntity(new int[]{1})).isFalse();
		assertThat(PageDataInterceptor.isOrHoldsAnEntity(new Object[]{someEntity()})).isTrue();
	}
}
