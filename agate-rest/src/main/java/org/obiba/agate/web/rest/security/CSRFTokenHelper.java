package org.obiba.agate.web.rest.security;

import com.google.common.base.Strings;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.NewCookie;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.obiba.agate.service.ConfigurationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Helper class to manage CSRF tokens.
 */
@Component
public class CSRFTokenHelper {

  public static final String CSRF_TOKEN_HEADER = "X-XSRF-TOKEN";

  public static final String CSRF_TOKEN_COOKIE_NAME = "XSRF-TOKEN";

  private final ConfigurationService configurationService;

  @Inject
  public CSRFTokenHelper(ConfigurationService configurationService) {
    this.configurationService = configurationService;
  }

  /**
   * Create a new CSRF token cookie. If a token is already associated with the current user's session, it is reused.
   * @return a NewCookie containing the CSRF token, or null if no subject is authenticated
   */
  public NewCookie createCsrfTokenCookie() {
    String csrfToken = getOrGenerateCsrfToken();
    if (csrfToken == null) {
      return null;
    }
    return new NewCookie.Builder(CSRF_TOKEN_COOKIE_NAME)
        .value(csrfToken)
        .path(getCookiePath())
        .maxAge(-1)
        .httpOnly(false)
        .secure(true)
        .sameSite(NewCookie.SameSite.LAX)
        .build();
  }

  /**
   * Create a CSRF token cookie that will delete the cookie from the client.
   * @return a NewCookie that will delete the CSRF token cookie from the client
   */
  public NewCookie deleteCsrfTokenCookie() {
    return new NewCookie.Builder(CSRF_TOKEN_COOKIE_NAME)
        .value(null)
        .comment("Agate session deleted")
        .path(getCookiePath())
        .maxAge(0)
        .httpOnly(false)
        .secure(true)
        .sameSite(NewCookie.SameSite.LAX)
        .build();
  }

  /**
   * Validate the XSRF token sent with the request against the token stored in the user's session.
   * The validation is skipped for an anonymous request (sign-in, sign-up, password reset...), which acts on behalf of
   * no one, even when it carries a stale session or SSO cookie.
   * @param token the token sent with the request (header or form field)
   * @return true if the request is anonymous or the token matches the session's one, false otherwise
   */
  public boolean validateXsrfToken(String token) {
    Subject subject = SecurityUtils.getSubject();
    if (!subject.isAuthenticated()) return true;
    // a session that has not given its token yet (e.g. opened by the SSO cookie on this very request) cannot match
    Session session = subject.getSession(false);
    String sessionToken = session == null ? null : (String) session.getAttribute(CSRF_TOKEN_COOKIE_NAME);
    return !Strings.isNullOrEmpty(sessionToken) && sessionToken.equals(token);
  }

  /**
   * Get the XSRF token of the current session, to be sent by a form that cannot set the XSRF header.
   * @return the token, or null if there is no session
   */
  public String getCsrfToken() {
    return getOrGenerateCsrfToken();
  }

  //
  // Private methods
  //

  private String getOrGenerateCsrfToken() {
    // an anonymous subject has no session: no token
    Session session = SecurityUtils.getSubject().getSession(false);
    if (session == null) {
      return null;
    }
    String csrfToken = (String) session.getAttribute(CSRF_TOKEN_COOKIE_NAME);
    if (csrfToken == null) {
      csrfToken = UUID.randomUUID().toString();
      session.setAttribute(CSRF_TOKEN_COOKIE_NAME, csrfToken);
    }
    return csrfToken;
  }

  private String getCookiePath() {
    String contextPath = configurationService.getContextPath();
    return Strings.isNullOrEmpty(contextPath) ? "/" : contextPath;
  }
}
