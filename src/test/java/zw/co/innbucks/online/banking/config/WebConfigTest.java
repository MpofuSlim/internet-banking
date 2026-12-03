package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WebConfig — which pages a separate frontend can read as JSON")
class WebConfigTest {

	private static final List<PathPattern> PATTERNS = Arrays.stream(WebConfig.PAGE_DATA_PATHS)
			.map(PathPatternParser.defaultInstance::parse)
			.toList();

	/**
	 * A page left off the list answers a frontend with its HTML, and the frontend cannot show that screen. Every
	 * GET address of every page controller (staff and customer) has to be covered, so a page added later cannot
	 * be forgotten. The sign-in pages are the exception: a frontend posts to them, it does not read them.
	 */
	@Test
	@DisplayName("every staff and customer page address can be read as JSON")
	void everyPageIsCovered() throws Exception {

		var scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));

		var uncovered = new ArrayList<String>();
		int pages = 0;
		for (var candidate : scanner.findCandidateComponents("zw.co.innbucks.online.banking.controller")) {
			var type = Class.forName(candidate.getBeanClassName());
			// Only the application's own controllers: the test sources declare stand-in controllers of their own.
			if (type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")
					|| AnnotatedElementUtils.hasAnnotation(type, RestController.class)
					|| type.getName().endsWith(".AuthController") || type.getName().endsWith("ErrorController")) {
				continue;
			}
			var mapping = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
			var prefixes = mapping == null || mapping.path().length == 0 ? new String[]{""} : mapping.path();

			for (var method : type.getDeclaredMethods()) {
				var get = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
				if (get == null || (get.method().length > 0 && Arrays.stream(get.method())
						.noneMatch(m -> m.name().equals("GET")))) {
					continue;
				}
				var paths = get.path().length == 0 ? new String[]{""} : get.path();
				for (var prefix : prefixes) {
					for (var path : paths) {
						var address = join(prefix, path).replaceAll("\\{[^}]+}", "x");
						pages++;
						if (PATTERNS.stream().noneMatch(p -> p.matches(PathContainer.parsePath(address)))) {
							uncovered.add(type.getSimpleName() + " " + address);
						}
					}
				}
			}
		}

		assertThat(pages).as("page addresses found").isGreaterThan(50);
		assertThat(uncovered).as("page addresses a frontend cannot read as JSON").isEmpty();
	}

	@Test
	@DisplayName("customer pages are on the list as well as staff pages")
	void customerPagesAreListed() {

		for (var address : List.of("/accounts", "/accounts/x/statement", "/transfer/", "/payment/zimra/registration",
				"/transactions/x", "/beneficiaries", "/profiles", "/back-office/clients", "/")) {
			assertThat(PATTERNS.stream().anyMatch(p -> p.matches(PathContainer.parsePath(address))))
					.as(address).isTrue();
		}
	}

	private static String join(String prefix, String path) {

		var joined = (prefix.endsWith("/") || path.isEmpty() || path.startsWith("/") ? prefix + path : prefix + "/" + path)
				.replace("//", "/");
		return joined.isEmpty() ? "/" : joined.startsWith("/") ? joined : "/" + joined;
	}
}
