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

import com.google.common.collect.Lists;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.NewCookie;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.session.Session;
import org.apache.shiro.subject.Subject;
import org.obiba.agate.service.ConfigurationService;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * The cookies that keep the session of an authenticated user: the session ID and the XSRF token. They are given by
 * the REST responses and by the pages, so that a user who arrives with the SSO cookie only gets them before any write
 * request.
 */
@Component
public class SessionCookieHelper {

  private final ConfigurationService configurationService;

  private final CSRFTokenHelper csrfTokenHelper;

  @Inject
  public SessionCookieHelper(ConfigurationService configurationService, CSRFTokenHelper csrfTokenHelper) {
    this.configurationService = configurationService;
    this.csrfTokenHelper = csrfTokenHelper;
  }

  /**
   * @return the session ID and XSRF token cookies of the current subject, none if it is not authenticated
   */
  public List<NewCookie> createSessionCookies() {
    List<NewCookie> cookies = Lists.newArrayList();
    Subject subject = SecurityUtils.getSubject();
    if (!subject.isAuthenticated()) return cookies;

    Session session = subject.getSession();
    session.touch();
    int timeout = (int) (session.getTimeout() / 1000);
    cookies.add(new NewCookie.Builder(AuthenticationInterceptor.AGATE_SESSION_ID_COOKIE_NAME)
        .value(session.getId().toString())
        .path(configurationService.getContextPath() + "/")
        .maxAge(timeout)
        .secure(true)
        .httpOnly(true)
        .sameSite(NewCookie.SameSite.LAX)
        .build());
    NewCookie csrfCookie = csrfTokenHelper.createCsrfTokenCookie();
    if (csrfCookie != null) cookies.add(csrfCookie);
    return cookies;
  }
}
