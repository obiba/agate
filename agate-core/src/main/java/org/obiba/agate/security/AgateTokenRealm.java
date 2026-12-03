/*
 * Copyright (c) 2019 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.obiba.agate.security;

import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.apache.shiro.authc.*;
import org.apache.shiro.authc.credential.AllowAllCredentialsMatcher;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.authz.SimpleAuthorizationInfo;
import org.apache.shiro.cache.MemoryConstrainedCacheManager;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.obiba.agate.domain.AgateRealm;
import org.obiba.agate.domain.Ticket;
import org.obiba.agate.domain.User;
import org.obiba.agate.service.NoSuchTicketException;
import org.obiba.agate.service.TicketService;
import org.obiba.agate.service.TokenUtils;
import org.obiba.agate.service.UserService;
import org.obiba.shiro.authc.TicketAuthenticationToken;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import jakarta.inject.Inject;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Realm for users defined in Agate's database accessing using an OAuth2 token (ticket).
 */
@Component
public class AgateTokenRealm extends AuthorizingRealm implements InitializingBean {
  @Inject
  private UserService userService;

  @Inject
  private TicketService ticketService;

  @Inject
  private TokenUtils tokenUtils;

  @Override
  public void afterPropertiesSet() throws Exception {
    // the roles depend on the ticket and on the user, which can change while the ticket lives (logout, role change,
    // account disabled): a cached authorization would outlive them. To be disabled before a cache manager is set, which
    // otherwise creates the authorization cache.
    setAuthorizationCachingEnabled(false);
    setCacheManager(new MemoryConstrainedCacheManager());
    setCredentialsMatcher(new AllowAllCredentialsMatcher());
  }

  @Override
  public boolean supports(AuthenticationToken token) {
    return token instanceof TicketAuthenticationToken;
  }

  @Override
  public String getName() {
    return AgateRealm.AGATE_TOKEN_REALM.getName();
  }

  @Override
  protected AuthenticationInfo doGetAuthenticationInfo(AuthenticationToken token) throws AuthenticationException {
    String username;
    TicketAuthenticationToken ticketAuthenticationToken = (TicketAuthenticationToken) token;
    String ticketId = ticketAuthenticationToken.getTicketId();

    try {
      Ticket ticket = ticketService.getTicket(ticketAuthenticationToken.getTicketId());
      ticket.addEvent("agate", "validate");
      ticketService.save(ticket);
      username = ticket.getUsername();
    } catch (NoSuchTicketException e) {
      throw new ExpiredCredentialsException("Ticket cannot be found.");
    }

    // Null username is invalid
    if (username == null) {
      throw new AccountException("Null usernames are not allowed by this realm.");
    }

    User user = userService.findActiveUser(username);
    if (user == null) user = userService.findActiveUserByEmail(username);

    if (user == null || !user.isEnabled()) {
      throw new UnknownAccountException("No account found for user [" + username + "]");
    }
    username = user.getName();

    List<String> principals = Lists.newArrayList(username);
    if (!Strings.isNullOrEmpty(ticketId)) principals.add(ticketId);
    return new SimpleAuthenticationInfo(new SimplePrincipalCollection(principals, getName()), token.getCredentials());
  }

  /**
   * The roles depend on the kind of ticket the signed token refers to:
   * <ul>
   *   <li>a ticket delegated to an application through an OAuth2 authorization grants only the authorized scopes,</li>
   *   <li>a sign-in ticket (SSO) grants the user's role, as a direct sign-in does,</li>
   *   <li>any other ticket (OAuth2 password grant, ticket created before the sign-in flag) grants no role.</li>
   * </ul>
   * A ticket ID that is not a signed token grants no role: ticket IDs are not secret enough to act on behalf of a user.
   * The ticket is looked up each time, so that a ticket deleted on logout or expired grants nothing anymore.
   */
  @Override
  protected AuthorizationInfo doGetAuthorizationInfo(PrincipalCollection principals) {
    Collection<?> thisPrincipals = principals.fromRealm(getName());
    if (thisPrincipals == null || thisPrincipals.size() < 2) return new SimpleAuthorizationInfo();

    Iterator<?> iterator = thisPrincipals.iterator();
    String username = iterator.next().toString();
    String token = iterator.next().toString();
    if (!isToken(token)) return new SimpleAuthorizationInfo();

    Claims claims;
    Ticket ticket;
    try {
      claims = tokenUtils.parseClaims(token);
      ticket = ticketService.getTicket(claims.getId());
    } catch (JwtException | IllegalArgumentException | NoSuchTicketException e) {
      return new SimpleAuthorizationInfo();
    }

    if (ticket.hasAuthorization()) return new SimpleAuthorizationInfo(getScopes(claims));
    // any other token given to an application (OAuth2 password grant), or a ticket created before this flag existed
    if (!ticket.isSignIn()) return new SimpleAuthorizationInfo();

    User user = userService.findActiveUser(username);
    if (user == null || !user.isEnabled()) return new SimpleAuthorizationInfo();
    Set<String> roles = Sets.newHashSet(Roles.AGATE_USER.toString()); // adding agate-user role implicitly, as AgateUserRealm
    if (!Strings.isNullOrEmpty(user.getRole())) roles.add(user.getRole());
    return new SimpleAuthorizationInfo(roles);
  }

  private boolean isToken(String token) {
    return token.split("\\.").length == 3;
  }

  private Set<String> getScopes(Claims claims) {
    Map<?, ?> context = claims.get("context", Map.class);
    Object scopes = context == null ? null : context.get("scopes");
    if (!(scopes instanceof Collection)) return Sets.newHashSet();
    return ((Collection<?>) scopes).stream().map(Object::toString).collect(Collectors.toSet());
  }
}
