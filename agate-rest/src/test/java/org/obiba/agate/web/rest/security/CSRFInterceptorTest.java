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

import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Cookie;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.obiba.agate.web.rest.ticket.TicketsResource;
import org.obiba.shiro.realm.ObibaRealm;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Write requests authenticated by the SSO cookie must carry the XSRF token, as those authenticated by the session
 * cookie do.
 */
class CSRFInterceptorTest {

  private static final String HOST = "agate.example.org";

  private static final String TOKEN = "valid-token";

  private CSRFTokenHelper csrfTokenHelper;

  private CSRFInterceptor interceptor;

  private ContainerRequestContext request;

  private Map<String, Cookie> cookies;

  private MultivaluedMap<String, String> headers;

  @BeforeEach
  void setUp() {
    csrfTokenHelper = mock(CSRFTokenHelper.class);
    when(csrfTokenHelper.validateXsrfToken(any())).thenReturn(false);
    when(csrfTokenHelper.validateXsrfToken(TOKEN)).thenReturn(true);
    interceptor = new CSRFInterceptor(true, "", "", csrfTokenHelper);

    cookies = new HashMap<>();
    headers = new MultivaluedHashMap<>();
    request = mock(ContainerRequestContext.class);
    when(request.getCookies()).thenReturn(cookies);
    when(request.getHeaders()).thenReturn(headers);
    when(request.getHeaderString(anyString())).thenAnswer(invocation -> headers.getFirst(invocation.getArgument(0)));
    headers.putSingle("Host", HOST);
    headers.putSingle("Referer", "https://" + HOST + "/profile");
    request("POST", "users/_current");
  }

  @Test
  void ssoCookieWriteWithoutTokenIsRejected() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);

    assertThrows(ForbiddenException.class, () -> interceptor.filter(request));
  }

  @Test
  void ssoCookieWriteWithTokenPasses() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    headers.putSingle(CSRFTokenHelper.CSRF_TOKEN_HEADER, TOKEN);

    assertDoesNotThrow(() -> interceptor.filter(request));
  }

  @Test
  void sessionCookieWriteWithoutTokenIsRejected() {
    cookie(AuthenticationInterceptor.AGATE_SESSION_ID_COOKIE_NAME);

    assertThrows(ForbiddenException.class, () -> interceptor.filter(request));
  }

  @Test
  void readWithSsoCookieDoesNotNeedToken() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    request("GET", "users/_current");

    assertDoesNotThrow(() -> interceptor.filter(request));
    verify(csrfTokenHelper, never()).validateXsrfToken(any());
  }

  @Test
  void applicationRequestDoesNotNeedToken() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    headers.putSingle(ObibaRealm.APPLICATION_AUTH_HEADER, "Basic xyz");

    assertDoesNotThrow(() -> interceptor.filter(request));
    verify(csrfTokenHelper, never()).validateXsrfToken(any());
  }

  @Test
  void authorizationHeaderRequestWithSsoCookieDoesNotNeedToken() {
    // e.g. OAuth2 client authenticating on the token endpoint from a browser of the domain
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    headers.putSingle("Authorization", "Basic xyz");
    request("POST", "oauth2/token");

    assertDoesNotThrow(() -> interceptor.filter(request));
    verify(csrfTokenHelper, never()).validateXsrfToken(any());
  }

  @Test
  void signoutDoesNotNeedToken() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    request("DELETE", "/auth/session/_current");

    assertDoesNotThrow(() -> interceptor.filter(request));
  }

  @Test
  void requestWithoutCookieDoesNotNeedToken() {
    // e.g. API client with a bearer token
    assertDoesNotThrow(() -> interceptor.filter(request));
    verify(csrfTokenHelper, never()).validateXsrfToken(any());
  }

  @Test
  void consentFormLeavesTokenCheckToResource() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    request("POST", "oauth2/authz");

    assertDoesNotThrow(() -> interceptor.filter(request));
    verify(request).setProperty(CSRFInterceptor.FORM_TOKEN_REQUIRED, Boolean.TRUE);
  }

  @Test
  void consentFormWithHeaderTokenDoesNotDelegate() {
    cookie(TicketsResource.TICKET_COOKIE_NAME);
    request("POST", "oauth2/authz");
    headers.putSingle(CSRFTokenHelper.CSRF_TOKEN_HEADER, TOKEN);

    assertDoesNotThrow(() -> interceptor.filter(request));
    verify(request, never()).setProperty(anyString(), any());
  }

  @Test
  void notInProductionDoesNotCheck() {
    interceptor = new CSRFInterceptor(false, "", "", csrfTokenHelper);
    cookie(TicketsResource.TICKET_COOKIE_NAME);

    assertDoesNotThrow(() -> interceptor.filter(request));
  }

  private void request(String method, String path) {
    when(request.getMethod()).thenReturn(method);
    UriInfo uriInfo = mock(UriInfo.class);
    when(uriInfo.getPath()).thenReturn(path);
    when(request.getUriInfo()).thenReturn(uriInfo);
  }

  private void cookie(String name) {
    cookies.put(name, new Cookie.Builder(name).value("value").build());
  }
}
