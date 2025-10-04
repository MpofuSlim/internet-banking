package zw.co.innbucks.online.banking.util;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.WordUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import ua_parser.Parser;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Slf4j
public class WebUtil {

    private WebUtil() {

    }

    public static boolean hasPermission(String permission) {

        if (permission == null) {
            return false;
        }

        if (Objects.isNull(getCurrentUser())) {
            return false;
        }

        if (Objects.isNull(getCurrentUser().getAuthorities())) {
            return false;
        }

        String finalPermission = permission;
        Optional<SimpleGrantedAuthority> grantedAuthority = getCurrentUser().getAuthorities()
                .stream()
                .filter(s -> s.getAuthority().equalsIgnoreCase(finalPermission))
                .findFirst();

        return grantedAuthority.isPresent();
    }

    public static boolean hasPermission(SystemPermission permission, Set<Permission> authorities) {

        if (Objects.isNull(permission) || CollectionUtils.isEmpty(authorities)) {
            return false;
        }

	    var grantedAuthority = authorities
                .stream()
                .filter(s -> s.getName() == (permission))
                .findFirst();

        return grantedAuthority.isPresent();
    }

    public static List<String> getPermissions() {

        List<String> permissions = new ArrayList<>();

        if (Objects.isNull(getCurrentUser()) ||
                CollectionUtils.isEmpty(getCurrentUser().getAuthorities())) {
            return permissions;
        }

        getCurrentUser().getAuthorities().forEach(s -> permissions.add(s.getAuthority()));

        return permissions;
    }

    public static String getClientIpAddress() {

        var clientIp = "Unknown";
        var request = getHttpServletRequest();

        if (Objects.nonNull(request)) {
            clientIp = request.getHeader("X-Forwarded-For");

            if (!StringUtils.hasText(clientIp)) {
                clientIp = request.getHeader("CF-Connecting-IP");
            }

            if (!StringUtils.hasText(clientIp)) {
                clientIp = request.getRemoteAddr();
            }
        }

        clientIp = clientIp.split(",")[0].trim();
        return clientIp.replaceAll("[\\[\\]]", "");
    }

    public static String getDeviceDetails() {

        String deviceDetails = "Unknown";
        var request = getHttpServletRequest();

        if (Objects.nonNull(request)) {

            var userAgent = request.getHeader("User-Agent");

            var parser = new Parser();
            var client = parser.parse(userAgent);

            if (Objects.nonNull(client)) {
                deviceDetails = client.userAgent.family
                        + " " + client.userAgent.major + "."
                        + client.userAgent.minor + " - "
                        + client.os.family + " " + client.os.major;
            }
        }

        return deviceDetails;
    }

    public static AuthenticatedUser getCurrentUser() {

        if (SecurityContextHolder.getContext() != null && SecurityContextHolder.getContext().getAuthentication() !=
                null && SecurityContextHolder.getContext().getAuthentication().getPrincipal() != null) {
            if (SecurityContextHolder.getContext().getAuthentication().getPrincipal() instanceof AuthenticatedUser) {
                return (AuthenticatedUser) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
            }
        }
        return null;
    }

    public static HttpServletRequest getHttpServletRequest() {

        if (RequestContextHolder.getRequestAttributes() != null &&
                RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes) {
            RequestContextHolder.getRequestAttributes();
            return ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
        }

        return null;
    }

    public static HttpSession getHttpSession() {

        ServletRequestAttributes attr = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
        HttpSession session = attr.getRequest().getSession();
        return session;
    }

    public static String getUserId() {

        if (Objects.isNull(getCurrentUser())) {
            return "";
        }

        return getCurrentUser().getId();
    }

    public static String getUserFullName() {

        if (Objects.isNull(getCurrentUser())) {
            return "";
        }

        return getCurrentUser().getFullName();
    }

    public static String getFirstName() {

        if (Objects.isNull(getCurrentUser())) {
            return "";
        }

        return getCurrentUser().getFirstName();
    }

    public static <T> T getSessionAttributeValue(String key) {

        return (T) getHttpSession().getAttribute(key);
    }

    public static String getUserAgent() {

        if (getCurrentUser() != null && getCurrentUser().getUserAgent() != null) {
            return getCurrentUser().getUserAgent();
        }

        if (getUserAgent(getHttpServletRequest()) != null) {
            return getUserAgent(getHttpServletRequest());
        }
        return null;
    }

    public static String getUserAgent(HttpServletRequest request) {

        String userAgent = request.getHeader("User-Agent");

        return userAgent;
    }

    public static boolean isAuthenticated() {

        return SecurityContextHolder.getContext().getAuthentication().isAuthenticated();
    }

    public static void removeSessionAttribute(String key) {

        getHttpSession().removeAttribute(key);

    }

    public static void setSessionAttributeValue(String key, Object value) {

        if (getSessionAttributeValue(key) != null) {
            getHttpSession().removeAttribute(key);
        }
        getHttpSession().setAttribute(key, value);
    }

    public static String getParticipantId() {

        if (Objects.isNull(getCurrentUser())) {
            return "";
        }

        return getCurrentUser().getParticipantId();
    }

    public static String getParticipantName() {

        if (Objects.isNull(getCurrentUser())) {
            return "";
        }

        return getCurrentUser().getParticipantName();
    }

    public static String getDisplayText(String value) {

        if (!StringUtils.hasText(value)) {
            return "- - -";
        }

        value = org.apache.commons.lang3.StringUtils.replace(value, "_", " ");

        return WordUtils.capitalizeFully(value);
    }

    public static String formatAmount(BigDecimal amount, String currency) {

        if (!Objects.isNull(amount)) {

            boolean isAmountNegative = amount.compareTo(BigDecimal.ZERO) < 0;
            amount = amount.abs();

            String formattedAmount = String.format("%.2f", amount);

            StringBuilder sb = new StringBuilder(formattedAmount);
            for (int i = formattedAmount.indexOf('.') - 3; i > 0; i -= 3) {
                sb.insert(i, ',');
            }

            if (StringUtils.hasText(currency)) {
                return isAmountNegative ? String.format("(-%s%s)", currency, sb) :
                        String.format("%s%s", currency, sb);
            }

            return isAmountNegative ? String.format("(-$%s)", sb) :
                    String.format("$%s", sb);
        }

        return "- - -";
    }

    public static String formatStatementAmount(BigDecimal amount) {

        if (!Objects.isNull(amount)) {

            boolean isAmountNegative = amount.compareTo(BigDecimal.ZERO) < 0;
            amount = amount.abs();

            String formattedAmount = String.format("%.2f", amount);

            StringBuilder sb = new StringBuilder(formattedAmount);
            for (int i = formattedAmount.indexOf('.') - 3; i > 0; i -= 3) {
                sb.insert(i, ',');
            }

            return isAmountNegative ? String.format("(-%s)", sb) :
                    String.format("%s", sb);
        }

        return "";
    }
}
