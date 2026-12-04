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

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Lists;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import org.apache.shiro.authc.UnknownAccountException;
import org.apache.shiro.authz.AuthorizationInfo;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.obiba.agate.domain.AgateRealm;
import org.obiba.agate.domain.Ticket;
import org.obiba.agate.domain.User;
import org.obiba.agate.service.NoSuchTicketException;
import org.obiba.agate.service.TicketService;
import org.obiba.agate.service.TokenUtils;
import org.obiba.agate.service.UserService;
import org.obiba.shiro.authc.TicketAuthenticationToken;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * The roles of a subject authenticated by a ticket (issue #778): a sign-in ticket (SSO) grants the user's role, a
 * ticket delegated through an OAuth2 authorization grants only its scopes, and nothing else grants any role.
 */
class AgateTokenRealmTest {

  private static final String USERNAME = "admin";

  private static final String TICKET_ID = "5f0c3a1b2c3d4e5f60718293";

  private static final String TOKEN = "header.payload.signature";

  private static final String ADMIN = Roles.AGATE_ADMIN.toString();

  private static final String USER = Roles.AGATE_USER.toString();

  @Mock
  private UserService userService;

  @Mock
  private TicketService ticketService;

  @Mock
  private TokenUtils tokenUtils;

  @InjectMocks
  private AgateTokenRealm realm;

  private User user;

  private Ticket ticket;

  @BeforeEach
  void setUp() throws Exception {
    MockitoAnnotations.openMocks(this);
    realm.afterPropertiesSet();

    user = User.newBuilder(USERNAME).role(Roles.AGATE_ADMIN).active().build();
    when(userService.findActiveUser(USERNAME)).thenReturn(user);

    ticket = new Ticket();
    ticket.setId(TICKET_ID);
    ticket.setUsername(USERNAME);
    ticket.setSignIn(true);
    when(ticketService.getTicket(TICKET_ID)).thenReturn(ticket);
    when(ticketService.getTicket(TOKEN)).thenReturn(ticket);

    whenTokenClaims(null);
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void signInTicketGrantsUserRole() {
    assertEquals(Set.of(ADMIN, USER), roles(principals(TOKEN)));
  }

  @Test
  void signInTicketSentAsBearerGrantsNoRole() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("Authorization", "Bearer " + TOKEN);
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

    assertNull(realm.doGetAuthorizationInfo(principals(TOKEN)).getRoles());
  }

  @Test
  void signInTicketOutsideOfRequestGrantsNoRole() {
    assertNull(realm.doGetAuthorizationInfo(principals(TOKEN)).getRoles());
  }

  @Test
  void rolesAreLoadedOncePerRequest() {
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    realm.doGetAuthorizationInfo(principals(TOKEN));
    realm.doGetAuthorizationInfo(principals(TOKEN));

    verify(ticketService, times(1)).getTicket(TICKET_ID);
  }

  @Test
  void signInTicketOfRegularUserGrantsUserRoleOnly() {
    user.setRole(Roles.AGATE_USER);
    assertEquals(Set.of(USER), roles(principals(TOKEN)));
  }

  @Test
  void delegatedTicketGrantsOnlyItsScopes() {
    ticket.setAuthorization("authz");
    whenTokenClaims(Lists.newArrayList("mica:read"));

    assertEquals(Set.of("mica:read"), roles(principals(TOKEN)));
  }

  @Test
  void delegatedTicketWithoutScopesGrantsNothing() {
    // its token has no scopes, as the token of a sign-in ticket: it must not be mistaken for one
    ticket.setAuthorization("authz");

    assertTrue(roles(principals(TOKEN)).isEmpty());
  }

  @Test
  void passwordGrantTicketGrantsNothing() {
    // OAuth2 password grant: no authorization and not a sign-in, its token is given to the application
    ticket.setSignIn(false);

    assertTrue(roles(principals(TOKEN)).isEmpty());
  }

  @Test
  void delegatedTicketIgnoresSignInFlag() {
    ticket.setAuthorization("authz");
    whenTokenClaims(Lists.newArrayList("mica:read"));

    assertEquals(Set.of("mica:read"), roles(principals(TOKEN)));
  }

  @Test
  void ticketIdWithoutTokenGrantsNothing() throws Exception {
    assertTrue(roles(principals(TICKET_ID)).isEmpty());
    verify(ticketService, never()).getTicket(anyString());
  }

  @Test
  void deletedTicketGrantsNothing() throws Exception {
    when(ticketService.getTicket(TICKET_ID)).thenThrow(NoSuchTicketException.withId(TICKET_ID));

    assertTrue(roles(principals(TOKEN)).isEmpty());
  }

  @Test
  void invalidOrExpiredTokenGrantsNothing() {
    when(tokenUtils.parseClaims(TOKEN)).thenThrow(new MalformedJwtException("invalid"));

    assertTrue(roles(principals(TOKEN)).isEmpty());
  }

  @Test
  void disabledUserGrantsNothing() {
    when(userService.findActiveUser(USERNAME)).thenReturn(null);

    assertTrue(roles(principals(TOKEN)).isEmpty());
  }

  @Test
  void roleChangeAppliesToTheLivingTicket() {
    PrincipalCollection principals = principals(TOKEN);
    newBrowserRequest();
    assertTrue(realm.hasRole(principals, ADMIN));

    user.setRole(Roles.AGATE_USER);

    newBrowserRequest();
    assertFalse(realm.hasRole(principals, ADMIN));
  }

  @Test
  void otherRealmPrincipalsGrantNothing() {
    assertTrue(roles(new SimplePrincipalCollection(Lists.newArrayList(USERNAME, TOKEN),
        AgateRealm.AGATE_USER_REALM.getName())).isEmpty());
  }

  @Test
  void ticketOfUnknownUserFailsAuthentication() throws Exception {
    ticket.setUsername("nobody@example.org");
    when(ticketService.getTicket(TOKEN)).thenReturn(ticket);

    assertThrows(UnknownAccountException.class,
        () -> realm.getAuthenticationInfo(new TicketAuthenticationToken(TOKEN, "/ws/users", "obibaid")));
  }

  @Test
  void ticketAuthenticationGivesUsernameAndToken() {
    PrincipalCollection principals = realm.getAuthenticationInfo(
        new TicketAuthenticationToken(TOKEN, "/ws/users", "obibaid")).getPrincipals();

    assertEquals(Lists.newArrayList(USERNAME, TOKEN), Lists.newArrayList(principals.fromRealm(realm.getName())));
    assertEquals(Set.of(ADMIN, USER), roles(principals));
  }

  private void whenTokenClaims(Object scopes) {
    Map<String, Object> context = scopes == null
        ? ImmutableMap.of("user", ImmutableMap.of())
        : ImmutableMap.of("user", ImmutableMap.of(), "scopes", scopes);
    Claims claims = Jwts.claims().subject(USERNAME).id(TICKET_ID).add("context", context).build();
    when(tokenUtils.parseClaims(TOKEN)).thenReturn(claims);
  }

  private PrincipalCollection principals(String ticketIdOrToken) {
    return new SimplePrincipalCollection(Lists.newArrayList(USERNAME, ticketIdOrToken), realm.getName());
  }

  /**
   * A new browser request, that sends the token as the SSO cookie.
   */
  private void newBrowserRequest() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setCookies(new jakarta.servlet.http.Cookie("obibaid", TOKEN));
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
  }

  private Set<String> roles(PrincipalCollection principals) {
    newBrowserRequest();
    AuthorizationInfo info = realm.doGetAuthorizationInfo(principals);
    return info == null || info.getRoles() == null ? Set.of() : Set.copyOf(info.getRoles());
  }
}
