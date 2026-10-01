package zw.co.innbucks.online.banking.util;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.WordUtils;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import ua_parser.Parser;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

@Slf4j
public class WebUtil {

    // Loading ua_parser's regex set is expensive, so share ONE parser rather than build one per call.
    // The audit list humanises a device per row (up to 50 a page); a fresh Parser each time would
    // re-read the whole regex file every row. Parser.parse is stateless and safe to share.
    private static final Parser UA_PARSER = new Parser();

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

    // SECURITY: IP validation pattern (IPv4 and IPv6)
    private static final String IPV4_PATTERN =
            "^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$";
    private static final String IPV6_PATTERN =
            "^([0-9a-fA-F]{1,4}:){7}[0-9a-fA-F]{1,4}$|^::$|^([0-9a-fA-F]{1,4}:){1,7}:$|^:(:([0-9a-fA-F]{1,4})){1,7}$";

    public static String getClientIpAddress() {

        var request = getHttpServletRequest();

        // Background threads (jobs, session-expiry listeners) carry no request — "Unknown" is the
        // expected answer there, not an anomaly worth logging.
        if (Objects.isNull(request)) {
            return "Unknown";
        }

        // SECURITY: Priority order for trusted proxy chain (CloudFlare → AWS ALB → App)
        // 1. CF-Connecting-IP is authoritative when behind CloudFlare (CloudFlare strips client-provided values)
        var clientIp = request.getHeader("CF-Connecting-IP");

        // 2. Fallback to X-Forwarded-For rightmost IP (added by trusted proxy, not client)
        if (!StringUtils.hasText(clientIp) || !isValidIpAddress(clientIp)) {
            String forwardedFor = request.getHeader("X-Forwarded-For");
            if (StringUtils.hasText(forwardedFor)) {
                String[] ips = forwardedFor.split(",");
                // Use rightmost IP - this is added by the closest trusted proxy
                clientIp = ips[ips.length - 1].trim();
            }
        }

        // 3. Last resort: direct connection IP
        if (!StringUtils.hasText(clientIp) || !isValidIpAddress(clientIp)) {
            clientIp = request.getRemoteAddr();
        }

        if (!StringUtils.hasText(clientIp)) {
            return "Unknown";
        }

        // Clean up and validate
        clientIp = clientIp.trim().replaceAll("[\\[\\]]", "");

        // Final validation — a live request whose resolved address still fails validation is the
        // one case genuinely worth a warning
        if (!isValidIpAddress(clientIp)) {
            log.warn("Invalid IP address detected: {}", clientIp);
            return "Unknown";
        }

        return clientIp;
    }

    private static boolean isValidIpAddress(String ip) {
        if (!StringUtils.hasText(ip)) {
            return false;
        }
        String cleanIp = ip.trim().replaceAll("[\\[\\]]", "");
        return cleanIp.matches(IPV4_PATTERN) || cleanIp.matches(IPV6_PATTERN) || "localhost".equalsIgnoreCase(cleanIp);
    }

    public static String getDeviceDetails() {

        var request = getHttpServletRequest();
        return Objects.isNull(request) ? "Unknown" : getDeviceDetails(request.getHeader("User-Agent"));
    }

    /**
     * Humanises a raw User-Agent into "Chrome 150.0 - Windows 10". The audit trail stores the raw
     * header (a forensic record shows exactly what the client sent), but a raw UA is not something to
     * make an auditor read — so the screen shows this instead.
     */
    public static String getDeviceDetails(String userAgent) {

        // A client is free to send no User-Agent at all, and the parser answers a header-less request
        // with a client whose userAgent/os fields are null rather than throwing. Dereferencing those
        // blindly turned such a request into an NPE inside the authentication failure listener.
        if (!StringUtils.hasText(userAgent)) {
            return "Unknown";
        }

        var client = UA_PARSER.parse(userAgent);

        if (Objects.nonNull(client) && Objects.nonNull(client.userAgent) && Objects.nonNull(client.os)) {
            return client.userAgent.family
                    + " " + client.userAgent.major + "."
                    + client.userAgent.minor + " - "
                    + client.os.family + " " + client.os.major;
        }

        return "Unknown";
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

    // Returns a new list with the current approver/rejector's full name prepended, preserving any
    // existing entries. Used by every resource's approve/reject flow (transaction, batch,
    // beneficiary, standing order, service request) so the "record who acted" idiom lives in one
    // place rather than being copy-pasted per service.
    public static List<String> prependCurrentUser(List<String> existing) {

        List<String> updated = new ArrayList<>();
        updated.add(getUserFullName());
        if (existing != null) {
            updated.addAll(existing);
        }
        return updated;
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

    public static String getGroupId() {

        if (Objects.isNull(getCurrentUser())) {
            return null;
        }

        return getCurrentUser().getGroupId();
    }

    public static String getGroupName() {

        if (Objects.isNull(getCurrentUser())) {
            return null;
        }

        return getCurrentUser().getGroupName();
    }

    /**
     * Department filtering applies only when the current user is assigned to a department.
     * Cross-department staff (admin, system support) and non-back-office users carry no
     * department, so they see everything — the break-glass path is "hold no department",
     * not a role exemption (mirrors the approval-segregation rule).
     */
    public static boolean isGroupFilterRequired() {

        return StringUtils.hasText(getGroupId());
    }

    /**
     * True when the current user may see/act on a resource owned by {@code resourceGroupId}.
     * Skips the check for department-less users (full visibility) and for resources with no
     * department (client-initiated or pre-migration rows). View controllers call this to
     * redirect on denial; API controllers use {@link #validateGroupAccess(String)}.
     */
    public static boolean hasGroupAccess(String resourceGroupId) {

        if (!isGroupFilterRequired()) {
            return true;
        }
        if (resourceGroupId == null) {
            return true;
        }
        return resourceGroupId.equals(getGroupId());
    }

    /**
     * API-side guard — throws when the current user has no access to the resource's department.
     * View controllers must use {@link #hasGroupAccess(String)} and redirect instead, because the
     * exception handler renders JSON rather than an HTML redirect.
     */
    @SneakyThrows
    public static void validateGroupAccess(String resourceGroupId) {

        if (!hasGroupAccess(resourceGroupId)) {
            throw new ValidationException("You do not have access to this resource");
        }
    }

    public static String getDisplayText(String value) {

        if (!StringUtils.hasText(value)) {
            return "- - -";
        }

        value = org.apache.commons.lang3.StringUtils.replace(value, "_", " ");

        String result = WordUtils.capitalizeFully(value);

        // Keep known acronyms uppercase — capitalizeFully mangles them (RTGS -> Rtgs, ZIPIT -> Zipit,
        // STP -> Stp). Mirrors TRANSACTION_TYPE_ACRONYMS in helper.js so the details page and the
        // list agree.
        for (String acronym : new String[]{"RTGS", "ZIPIT", "STP", "ZIMRA"}) {
            result = result.replaceAll("(?i)\\b" + acronym + "\\b", acronym);
        }

        return result;
    }

    private static final DateTimeFormatter EMAIL_DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    public static String formatEmailDate(LocalDate date) {

        return Objects.isNull(date) ? "" : date.format(EMAIL_DATE_FORMAT);
    }

    /**
     * A percentage rate for display: at least two decimals, and no trailing zeros past them — 12.0000 reads
     * "12.00", 12.3750 reads "12.375". Rates are stored to four decimals, and a raw BigDecimal in a template
     * prints every one of them. Null stays null so a template's own fallback still applies.
     */
    public static String formatRate(BigDecimal rate) {

        if (Objects.isNull(rate)) {
            return null;
        }
        var stripped = rate.stripTrailingZeros();
        return (stripped.scale() < 2 ? stripped.setScale(2) : stripped).toPlainString();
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
                return isAmountNegative ? String.format("(-%s %s)", currency, sb) :
                        String.format("%s %s", currency, sb);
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
