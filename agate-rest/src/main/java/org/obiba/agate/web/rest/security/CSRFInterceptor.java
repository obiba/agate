/*
 * Copyright (c) 2019 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.obiba.agate.web.rest.security;

import com.google.common.base.Splitter;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import org.obiba.agate.web.rest.ticket.TicketsResource;
import org.obiba.shiro.realm.ObibaRealm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.regex.Pattern;

public class CSRFInterceptor implements ContainerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(CSRFInterceptor.class);

  private static final String HOST_HEADER = "Host";

  private static final String REFERER_HEADER = "Referer";

  private static final String USER_AGENT_HEADER = "User-Agent";

  private static final Pattern localhostPattern = Pattern.compile("^http[s]?://localhost:");

  private static final Pattern loopbackhostPattern = Pattern.compile("^http[s]?://127\\.0\\.0\\.1:");

  private static final List<String> SAFE_METHODS = Lists.newArrayList("GET", "HEAD", "OPTIONS", "TRACE");

  /**
   * Request property telling the resource that it must check the XSRF token sent as a form field.
   */
  public static final String FORM_TOKEN_REQUIRED = "agate.xsrf.form-token-required";

  /**
   * Form field of the XSRF token, for the HTML forms that cannot send the XSRF header.
   */
  public static final String FORM_TOKEN_FIELD = "xsrf_token";

  /**
   * Paths of the resources that check the XSRF token sent as a form field.
   */
  private static final String SIGNOUT_PATH = "auth/session/_current";

  private static final List<String> FORM_TOKEN_PATHS = Lists.newArrayList("oauth2/authz");

  private final boolean productionMode;

  private final List<String> csrfAllowedHosts;

  private final List<String> csrfAllowedAgents;

  private final CSRFTokenHelper csrfTokenHelper;

  public CSRFInterceptor(boolean productionMode, String csrfAllowedHosts, String csrfAllowedAgents, CSRFTokenHelper csrfTokenHelper) {
    this.productionMode = productionMode;
    this.csrfAllowedHosts = Strings.isNullOrEmpty(csrfAllowedHosts) ? Lists.newArrayList() : Splitter.on(",").splitToList(csrfAllowedHosts.trim());
    this.csrfAllowedAgents = Strings.isNullOrEmpty(csrfAllowedAgents) ? Lists.newArrayList() : Splitter.on(",").splitToList(csrfAllowedAgents.trim());
    this.csrfTokenHelper = csrfTokenHelper;
  }

  @Override
  public void filter(ContainerRequestContext requestContext)
      throws IOException {
    if (!productionMode || csrfAllowedHosts.contains("*")) return;

    if (isAuthenticatedByCookie(requestContext) && !isHeaderAuthentication(requestContext) && !isSignout(requestContext)) {
      String method = requestContext.getMethod();
      if (!SAFE_METHODS.contains(method)) {
        String xsrfToken = requestContext.getHeaderString(CSRFTokenHelper.CSRF_TOKEN_HEADER);
        log.debug("{}: {}", CSRFTokenHelper.CSRF_TOKEN_HEADER, xsrfToken);
        if (!csrfTokenHelper.validateXsrfToken(xsrfToken)) {
          if (isFormTokenPath(requestContext)) {
            // a plain HTML form cannot send the header: the resource checks the token sent as a form field
            requestContext.setProperty(FORM_TOKEN_REQUIRED, Boolean.TRUE);
          } else {
            log.warn("XSRF token validation failed. Are you sending the '{}' HTTP header with the XSRF token value?", CSRFTokenHelper.CSRF_TOKEN_HEADER);
            throw new ForbiddenException("XSRF token validation failed");
          }
        }
      }
    } else {
      log.debug("Not authenticated by cookie, skipping CSRF token check");
    }

    String host = requestContext.getHeaderString(HOST_HEADER);
    if (matchesLocalhost(host)) return;

    String referer = requestContext.getHeaderString(REFERER_HEADER);
    if (referer != null) {
      String refererHostPort = "";
      try {
        URI refererURI = URI.create(referer);
        refererHostPort = refererURI.getHost() + (refererURI.getPort() > 0 ? ":" + refererURI.getPort() : "");
      } catch (Exception e) {
        // malformed url
      }
      // explicitly ok
      if (csrfAllowedHosts.contains(refererHostPort)) return;

      boolean forbidden = !referer.startsWith(String.format("https://%s/", host));
      if (forbidden) {
        log.warn("CSRF detection: Host={}, Referer={}", host, referer);
        log.info(">> You can add {} to csrf.allowed setting", refererHostPort);
        throw new ForbiddenException();
      }
    } else {
      String userAgent = requestContext.getHeaderString(USER_AGENT_HEADER);
      if (Strings.isNullOrEmpty(userAgent) || !matchesUserAgent(userAgent)) {
        log.warn("CSRF detection: Host={}, User-Agent={}", host, userAgent);
        log.info(">> Ensure 'Referer' HTTP header is set or allow this 'User-Agent' with 'csrf.allowed-agents' setting");
        throw new ForbiddenException("CSRF error");
      }
    }
  }

  private boolean matchesLocalhost(String host) {
    return localhostPattern.matcher(host).matches()
        || loopbackhostPattern.matcher(host).matches()
        || host.startsWith("localhost:")
        || host.startsWith("127.0.0.1:");
  }

  private boolean matchesUserAgent(String userAgent) {
    return csrfAllowedAgents.stream().anyMatch(ua -> userAgent.toLowerCase().contains(ua.toLowerCase()));
  }

  /**
   * Either the Agate session cookie or the SSO cookie, which every application of the domain sends.
   */
  private boolean isAuthenticatedByCookie(ContainerRequestContext requestContext) {
    return requestContext.getCookies().containsKey(AuthenticationInterceptor.AGATE_SESSION_ID_COOKIE_NAME)
        || requestContext.getCookies().containsKey(TicketsResource.TICKET_COOKIE_NAME);
  }

  private boolean isFormTokenPath(ContainerRequestContext requestContext) {
    String path = requestContext.getUriInfo().getPath();
    return FORM_TOKEN_PATHS.contains(path.startsWith("/") ? path.substring(1) : path);
  }

  /**
   * A cross-site request cannot set these headers: whatever cookie it sends, it is not forged.
   */
  private boolean isHeaderAuthentication(ContainerRequestContext requestContext) {
    return requestContext.getHeaders().containsKey(ObibaRealm.APPLICATION_AUTH_HEADER)
        || requestContext.getHeaders().containsKey(HttpHeaders.AUTHORIZATION);
  }

  /**
   * Signing out must always work, even with a session that has not given its token yet (e.g. opened by the SSO cookie
   * after the session cookie expired): a forged sign-out harms no data.
   */
  private boolean isSignout(ContainerRequestContext requestContext) {
    String path = requestContext.getUriInfo().getPath();
    return "DELETE".equals(requestContext.getMethod())
        && SIGNOUT_PATH.equals(path.startsWith("/") ? path.substring(1) : path);
  }
}