package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AssignableTypeFilter;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import zw.co.innbucks.online.banking.service.BackOfficeChangeHandler;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves every {@link BackOfficeOperation} has a handler bean behind it.
 *
 * <p>Without this, adding an operation is a two-step change where only the first step is enforced
 * by the compiler. A value with no handler captures cleanly, queues cleanly and is approved
 * cleanly — and then nothing is applied to the client's record. The checker is told the change went
 * through, the maker is told the change went through, and the only evidence otherwise is a failed
 * request nobody is watching for. Missing the OTHER way round (two beans claiming one operation) is
 * just as bad: which of the two actually runs depends on bean ordering, so the approved change and
 * the applied change need not be the same thing.
 *
 * <p>Discovery deliberately avoids booting a Spring context. The handlers pull in most of the
 * service layer through their constructors, so a context here would be slow, fragile and would fail
 * for reasons that have nothing to do with the registry. Instead the beans are found by classpath
 * scan and built with null constructor arguments — legitimate because {@code operation()} returns a
 * constant and touches no field.
 */
class BackOfficeOperationHandlerRegistryTest {

	private static final String HANDLER_PACKAGE = "zw.co.innbucks.online.banking.service.impl.handler";

	@Test
	@DisplayName("every operation has exactly one handler bean")
	void everyOperationIsClaimedByExactlyOneHandlerBean() throws Exception {

		List<BackOfficeOperation> claimed = discoverHandlerBeans().stream()
				.map(BackOfficeChangeHandler::operation)
				.toList();

		Set<BackOfficeOperation> distinct = claimed.stream()
				.collect(Collectors.toCollection(() -> EnumSet.noneOf(BackOfficeOperation.class)));

		assertThat(distinct)
				.as("every BackOfficeOperation needs a @Component handler under %s — an operation "
						+ "with no handler is approved and then never applied", HANDLER_PACKAGE)
				.containsExactlyInAnyOrder(BackOfficeOperation.values());

		assertThat(claimed)
				.as("two handlers claiming one operation makes the applied change depend on bean order")
				.hasSameSizeAs(distinct);
	}

	/**
	 * The handlers are package-private static nested classes annotated {@code @Component}. The
	 * annotation check is load-bearing: a class that loses it is still on the classpath and still
	 * implements the interface, but Spring never registers it, so the operation silently loses its
	 * handler. Dropping such a class here is what makes the coverage assertion above fail.
	 */
	private static List<BackOfficeChangeHandler> discoverHandlerBeans() throws Exception {

		var scanner = new ClassPathScanningCandidateComponentProvider(false);
		scanner.addIncludeFilter(new AssignableTypeFilter(BackOfficeChangeHandler.class));

		List<BackOfficeChangeHandler> handlers = new ArrayList<>();
		for (BeanDefinition definition : scanner.findCandidateComponents(HANDLER_PACKAGE)) {
			Class<?> type = ClassUtils.resolveClassName(definition.getBeanClassName(), null);
			if (type.isAnnotationPresent(Component.class)) {
				handlers.add(instantiateWithoutCollaborators(type));
			}
		}

		assertThat(handlers)
				.as("no handler beans were found under %s — the scan itself is broken, so the "
						+ "coverage assertion would pass vacuously", HANDLER_PACKAGE)
				.isNotEmpty();

		return handlers;
	}

	private static BackOfficeChangeHandler instantiateWithoutCollaborators(Class<?> type) throws Exception {

		Constructor<?>[] constructors = type.getDeclaredConstructors();
		assertThat(constructors)
				.as("%s must declare a single constructor for this test to build it dependency-free",
						type.getSimpleName())
				.hasSize(1);

		Constructor<?> constructor = constructors[0];
		ReflectionUtils.makeAccessible(constructor);
		return (BackOfficeChangeHandler) constructor.newInstance(new Object[constructor.getParameterCount()]);
	}
}
