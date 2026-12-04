package org.obiba.agate.web.interceptor;

import com.google.common.base.Strings;
import org.apache.shiro.SecurityUtils;
import org.apache.shiro.subject.Subject;
import org.obiba.agate.domain.AgateRealm;
import org.obiba.agate.domain.RealmConfig;
import org.obiba.agate.domain.User;
import org.obiba.agate.service.ConfigurationService;
import org.obiba.agate.service.RealmConfigService;
import org.obiba.agate.service.UserService;
import org.obiba.agate.domain.UserProfile;
import org.obiba.agate.web.rest.security.SessionCookieHelper;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.ext.RuntimeDelegate;
import org.springframework.web.method.HandlerMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class SessionInterceptor implements HandlerInterceptor {

  private static final Logger log = LoggerFactory.getLogger(SessionInterceptor.class);

  private final UserService userService;

  private final RealmConfigService realmConfigService;

  private final ConfigurationService configurationService;

  private final SessionCookieHelper sessionCookieHelper;

  @Inject
  public SessionInterceptor(UserService userService, RealmConfigService realmConfigService,
                            ConfigurationService configurationService, SessionCookieHelper sessionCookieHelper) {
    this.userService = userService;
    this.realmConfigService = realmConfigService;
    this.configurationService = configurationService;
    this.sessionCookieHelper = sessionCookieHelper;
  }

  /**
   * The pages give the session and XSRF token cookies, as the REST responses do: the write requests of a user who
   * arrived with the SSO cookie only can then carry the XSRF token. Not for static resources, which may be cached.
   */
  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (handler instanceof HandlerMethod) {
      RuntimeDelegate.HeaderDelegate<NewCookie> cookieDelegate = RuntimeDelegate.getInstance().createHeaderDelegate(NewCookie.class);
      sessionCookieHelper.createSessionCookies()
          .forEach(cookie -> response.addHeader(HttpHeaders.SET_COOKIE, cookieDelegate.toString(cookie)));
    }
    return true;
  }

  @Override
  public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) {
    if (modelAndView == null) return;
    Subject subject = SecurityUtils.getSubject();
    boolean otpSupport = true;
    if (subject.isAuthenticated() && (Strings.isNullOrEmpty(modelAndView.getViewName()) || !modelAndView.getViewName().startsWith("redirect:"))) {
      String username = subject.getPrincipal().toString();
      modelAndView.getModel().put("username", username);
      try {
        User user = userService.getCurrentUser();
        RealmConfig realmConfig = realmConfigService.findConfig(user.getRealm());
        if (realmConfig != null) {
          modelAndView.getModel().put("realmType", realmConfig.getType().getName());
          otpSupport = !AgateRealm.AGATE_OIDC_REALM.equals(realmConfig.getType());
        } else {
          modelAndView.getModel().put("realmType", String.join(",", subject.getPrincipals().getRealmNames()));
        }
        modelAndView.getModel().put("user", new UserProfile(user));
        modelAndView.getModel().put("otpEnabled", user.hasSecret());
      } catch (Exception e) {
        // user from Ini realm
        log.debug("User {} is not a Agate regular user", username);
        modelAndView.getModel().put("otpEnabled", configurationService.getConfiguration().hasSecretOtp());
        modelAndView.getModel().put("realmType", String.join(",", subject.getPrincipals().getRealmNames()));
      }
      modelAndView.getModel().put("otpSupport", otpSupport);
      modelAndView.getModel().put("realm", subject.getPrincipals().getRealmNames().stream().findFirst().orElse(null));
    }
    modelAndView.getModel().put("otpEnforced", configurationService.getConfiguration().isEnforced2FA());
  }

}
