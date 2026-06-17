package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Dead-permission guard: every BACK_OFFICE-scoped value must be referenced by
 * at least one enforcement point (SecurityConfig rule, @Secured annotation, a
 * service-layer check, or a template sec:authorize). A permission no code
 * checks grants nothing and silently misleads the role-matrix UI — either wire
 * it up or remove it.
 */
class BackOfficePermissionUsageTest {

	private static String enforcementSources;

	@BeforeAll
	static void readEnforcementSources() throws IOException {

		StringBuilder sources = new StringBuilder();
		List<Path> roots = List.of(
				Path.of("src/main/java/zw/co/innbucks/online/banking/config"),
				Path.of("src/main/java/zw/co/innbucks/online/banking/controller"),
				Path.of("src/main/java/zw/co/innbucks/online/banking/service"),
				Path.of("src/main/resources/templates"));

		for (Path root : roots) {
			try (Stream<Path> files = Files.walk(root)) {
				files.filter(f -> {
							String name = f.toString();
							return name.endsWith(".java") || name.endsWith(".html");
						})
						.forEach(f -> {
							try {
								sources.append(Files.readString(f));
							} catch (IOException e) {
								throw new RuntimeException(e);
							}
						});
			}
		}
		enforcementSources = sources.toString();
	}

	@Test
	void everyBackOfficePermissionIsEnforcedSomewhere() {

		SystemPermission.backOfficePermissions().forEach(permission ->
				assertThat(enforcementSources)
						.as("%s is never checked by SecurityConfig, a controller, a service or a template — "
								+ "wire it into an enforcement point or remove it from the catalog", permission)
						.contains(permission.name()));
	}
}
