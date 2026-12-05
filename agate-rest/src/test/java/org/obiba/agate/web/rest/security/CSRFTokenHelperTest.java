package org.obiba.agate.web.rest.security;

import jakarta.ws.rs.core.NewCookie;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.mgt.DefaultSecurityManager;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.apache.shiro.util.ThreadContext;
import org.easymock.EasyMock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.obiba.agate.service.ConfigurationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.easymock.EasyMock.*;

public class CSRFTokenHelperTest {

  private final ConfigurationService mockConfigurationService = createMock(ConfigurationService.class);

  @BeforeEach
  public void setUp() {
    expect(mockConfigurationService.getContextPath()).andReturn("/").anyTimes();
    replay(mockConfigurationService);
  }

  @AfterEach
  public void tearDown() {
    // do not leak the bound subject / security manager to other tests on this thread
    ThreadContext.unbindSubject();
    SecurityUtils.setSecurityManager(null);
  }


  @Test
  public void createCsrfTokenCookieReturnsNullWhenNoSubject() {
    ThreadContext.unbindSubject();
    SecurityUtils.setSecurityManager(new DefaultSecurityManager());
    NewCookie cookie = new CSRFTokenHelper(mockConfigurationService).createCsrfTokenCookie();
    assertThat(cookie).isNull();
  }

  @Test
  public void createCsrfTokenCookieGeneratesNewTokenWhenSessionHasNoToken() {
    Session mockSession = createMock(Session.class);
    expect(mockSession.getAttribute(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME)).andReturn(null);
    mockSession.setAttribute(EasyMock.eq(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME), EasyMock.anyString());
    replay(mockSession);

    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.getSession(false)).andReturn(mockSession);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    NewCookie cookie = new CSRFTokenHelper(mockConfigurationService).createCsrfTokenCookie();
    assertThat(cookie).isNotNull();
    assertThat(cookie.getName()).isEqualTo(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME);
    assertThat(cookie.getValue()).isNotEmpty();
    assertThat(cookie.getPath()).isEqualTo("/");
    assertThat(cookie.isSecure()).isTrue();
    assertThat(cookie.isHttpOnly()).isFalse();

    verify(mockSession, mockSubject);
  }

  @Test
  public void deleteCsrfTokenCookieReturnsCookieWithMaxAgeZero() {
    NewCookie cookie = new CSRFTokenHelper(mockConfigurationService).deleteCsrfTokenCookie();
    assertThat(cookie).isNotNull();
    assertThat(cookie.getName()).isEqualTo(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME);
    assertThat(cookie.getValue()).isNull();
    assertThat(cookie.getMaxAge()).isEqualTo(0);
    assertThat(cookie.getPath()).isEqualTo("/");
    assertThat(cookie.isSecure()).isTrue();
    assertThat(cookie.isHttpOnly()).isFalse();
  }

  @Test
  public void validateXsrfTokenReturnsTrueWhenNoSubject() {
    ThreadContext.unbindSubject();
    SecurityUtils.setSecurityManager(new DefaultSecurityManager());
    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken("any-token");
    assertThat(isValid).isTrue();
  }

  @Test
  public void validateXsrfTokenReturnsTrueWhenSubjectIsAnonymous() {
    // e.g. sign-in with a stale SSO cookie: nothing to protect
    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.isAuthenticated()).andReturn(false);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken(null);
    assertThat(isValid).isTrue();

    verify(mockSubject);
  }

  @Test
  public void validateXsrfTokenReturnsFalseWhenSessionTokenIsNull() {
    // e.g. session opened by the SSO cookie on this very request: it never gave its token
    Session mockSession = createMock(Session.class);
    expect(mockSession.getAttribute(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME)).andReturn(null);
    replay(mockSession);

    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.isAuthenticated()).andReturn(true);
    expect(mockSubject.getSession(false)).andReturn(mockSession);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken("any-token");
    assertThat(isValid).isFalse();

    verify(mockSession, mockSubject);
  }

  @Test
  public void validateXsrfTokenReturnsFalseWhenAuthenticatedWithoutSession() {
    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.isAuthenticated()).andReturn(true);
    expect(mockSubject.getSession(false)).andReturn(null);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken("any-token");
    assertThat(isValid).isFalse();

    verify(mockSubject);
  }

  @Test
  public void validateXsrfTokenReturnsFalseWhenTokenIsMissing() {
    Session mockSession = createMock(Session.class);
    expect(mockSession.getAttribute(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME)).andReturn("valid-token");
    replay(mockSession);

    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.isAuthenticated()).andReturn(true);
    expect(mockSubject.getSession(false)).andReturn(mockSession);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken(null);
    assertThat(isValid).isFalse();

    verify(mockSession, mockSubject);
  }

  @Test
  public void validateXsrfTokenReturnsTrueWhenHeaderTokenMatchesSessionToken() {
    Session mockSession = createMock(Session.class);
    expect(mockSession.getAttribute(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME)).andReturn("valid-token");
    replay(mockSession);

    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.isAuthenticated()).andReturn(true);
    expect(mockSubject.getSession(false)).andReturn(mockSession);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken("valid-token");
    assertThat(isValid).isTrue();

    verify(mockSession, mockSubject);
  }

  @Test
  public void validateXsrfTokenReturnsFalseWhenHeaderTokenDoesNotMatchSessionToken() {
    Session mockSession = createMock(Session.class);
    expect(mockSession.getAttribute(CSRFTokenHelper.CSRF_TOKEN_COOKIE_NAME)).andReturn("valid-token");
    replay(mockSession);

    Subject mockSubject = createMock(Subject.class);
    expect(mockSubject.isAuthenticated()).andReturn(true);
    expect(mockSubject.getSession(false)).andReturn(mockSession);
    ThreadContext.bind(mockSubject);
    replay(mockSubject);

    boolean isValid = new CSRFTokenHelper(mockConfigurationService).validateXsrfToken("invalid-token");
    assertThat(isValid).isFalse();

    verify(mockSession, mockSubject);
  }

}
