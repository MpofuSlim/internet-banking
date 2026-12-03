package zw.co.innbucks.online.banking.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.Entity;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.proxy.HibernateProxy;
import org.springframework.http.MediaType;
import org.springframework.validation.BindingResult;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.json.MappingJackson2JsonView;

import java.util.Collection;
import java.util.Map;

/**
 * Lets a page's data be read as JSON, from the page's own address, for a frontend that is not this
 * application's own pages (the admin portal, and the customer frontend).
 *
 * <p>Ask for the page with {@code Accept: application/json} and the response is the data the page's controller
 * put together for it, instead of the page. Nothing else changes: the same address, the same security rule,
 * the same checks in the controller, the same service calls. The page controllers are not touched, which is the
 * point — each frontend shows exactly what these pages show, decided by the same code.
 *
 * <p>Only the pages registered in WebConfig (staff and customer pages); a browser asking for HTML gets the page as
 * before, and a controller that redirects still redirects.
 *
 * <p>A database entity is never written out, whatever a controller put in the page: an entity can carry what
 * the template chose not to show (a user's password hash, for one). Such an entry is left out and named in
 * {@code _omitted}, so its absence is visible rather than silent; its data has its own API.
 */
@Slf4j
public class PageDataInterceptor implements HandlerInterceptor {

	public static final String OMITTED = "_omitted";

	private final ObjectMapper objectMapper;

	public PageDataInterceptor(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	@Override
	public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler,
	                       ModelAndView page) {

		if (page == null || !wantsJson(request)) {
			return;
		}
		var viewName = page.getViewName();
		if (viewName == null || viewName.startsWith("redirect:") || viewName.startsWith("forward:")) {
			return;
		}
		var view = new PageDataView(objectMapper);
		view.setExtractValueFromSingleKeyModel(false);
		page.setView(view);
	}

	static boolean wantsJson(HttpServletRequest request) {
		var accept = request.getHeader("Accept");
		if (accept == null) {
			return false;
		}
		try {
			var types = MediaType.parseMediaTypes(accept);
			MediaType.sortBySpecificityAndQuality(types);
			return !types.isEmpty() && MediaType.APPLICATION_JSON.includes(types.get(0))
					&& !types.get(0).isWildcardType();
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** The page's data as JSON, without entities. */
	static final class PageDataView extends MappingJackson2JsonView {

		PageDataView(ObjectMapper objectMapper) {
			super(objectMapper);
		}

		@Override
		protected Object filterModel(Map<String, Object> model) {
			var kept = new java.util.TreeMap<String, Object>();
			var omitted = new java.util.TreeSet<String>();
			model.forEach((name, value) -> {
				if (value instanceof BindingResult || name.startsWith("org.springframework")) {
					return;
				}
				if (isOrHoldsAnEntity(value)) {
					omitted.add(name);
					return;
				}
				kept.put(name, value);
			});
			if (!omitted.isEmpty()) {
				kept.put(OMITTED, omitted);
				log.debug("Page data left out {}: database entities are never written out", omitted);
			}
			return kept;
		}
	}

	static boolean isOrHoldsAnEntity(Object value) {
		if (value == null) {
			return false;
		}
		if (value instanceof HibernateProxy || value.getClass().isAnnotationPresent(Entity.class)) {
			return true;
		}
		if (value instanceof java.util.Optional<?> optional) {
			return optional.isPresent() && isOrHoldsAnEntity(optional.get());
		}
		if (value instanceof Collection<?> collection) {
			return collection.stream().anyMatch(PageDataInterceptor::isOrHoldsAnEntity);
		}
		if (value instanceof Map<?, ?> map) {
			return map.values().stream().anyMatch(PageDataInterceptor::isOrHoldsAnEntity)
					|| map.keySet().stream().anyMatch(PageDataInterceptor::isOrHoldsAnEntity);
		}
		if (value.getClass().isArray() && !value.getClass().getComponentType().isPrimitive()) {
			return java.util.Arrays.stream((Object[]) value).anyMatch(PageDataInterceptor::isOrHoldsAnEntity);
		}
		return false;
	}
}
