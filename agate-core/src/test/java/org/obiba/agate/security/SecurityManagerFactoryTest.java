/*
 * Copyright (c) 2026 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.obiba.agate.security;

import com.google.common.eventbus.EventBus;
import org.apache.shiro.cache.MemoryConstrainedCacheManager;
import org.apache.shiro.realm.AuthorizingRealm;
import org.apache.shiro.session.Session;
import org.apache.shiro.session.mgt.DefaultSessionManager;
import org.apache.shiro.session.mgt.SimpleSession;
import org.apache.shiro.session.mgt.eis.SessionDAO;
import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.apache.shiro.subject.support.DefaultSubjectContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.obiba.agate.domain.AgateRealm;
import org.obiba.agate.domain.RealmConfig;
import org.obiba.agate.domain.User;
import org.obiba.agate.event.UserDeletedEvent;
import org.obiba.agate.event.UserDisabledEvent;
import org.obiba.agate.service.ConfigurationService;
import org.obiba.agate.service.RealmConfigService;
import org.obiba.agate.service.UserService;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A user who is not active any more keeps neither sessions nor roles, whatever the realm.
 */
class SecurityManagerFactoryTest {

  private static final String REALM = "users-db";

  private final UserService userService = mock(UserService.class);

  private final EventBus eventBus = new EventBus();

  private final User user = User.newBuilder("jdoe").realm(REALM).active().build();

  private SecurityManagerFactory factory;

  private AuthorizingRealm realm;

  private SessionDAO sessionDAO;

  @BeforeEach
  void setUp() {
    user.setEmail("jdoe@example.org");
    user.setRole(Roles.AGATE_ADMIN);

    ConfigurationService configurationService = mock(ConfigurationService.class);
    when(configurationService.decrypt(any())).thenReturn("{\"url\":\"jdbc:mariadb://localhost/users\"}");
    RealmConfig config = mock(RealmConfig.class);
    when(config.getName()).thenReturn(REALM);
    when(config.getContent()).thenReturn("content");
    when(config.getType()).thenReturn(AgateRealm.AGATE_JDBC_REALM);
    realm = new AgateRealmFactory(userService, configurationService).build(config);

    factory = new SecurityManagerFactory(Set.of(realm), mock(RealmConfigService.class), userService,
        mock(AgateRealmFactory.class), eventBus);
    eventBus.register(factory);
    sessionDAO = ((DefaultSessionManager) factory.getObject().getSessionManager()).getSessionDAO();
    factory.getObject().setCacheManager(new MemoryConstrainedCacheManager());
  }

  @AfterEach
  void tearDown() throws Exception {
    factory.destroy();
  }

  @Test
  void disabledUserSessionsAreDeleted() {
    openSessions();
    eventBus.post(new UserDisabledEvent(user));
    assertOnlyOtherSessionsLeft();
  }

  @Test
  void deletedUserSessionsAreDeleted() {
    openSessions();
    eventBus.post(new UserDeletedEvent(user));
    assertOnlyOtherSessionsLeft();
  }

  @Test
  void configuredRealmRolesFollowTheUser() {
    PrincipalCollection principals = new SimplePrincipalCollection("jdoe", REALM);
    when(userService.findUser("jdoe")).thenReturn(user);
    when(userService.findActiveUser("jdoe")).thenReturn(user);
    assertThat(realm.hasRole(principals, Roles.AGATE_ADMIN.toString())).isTrue();

    when(userService.findActiveUser("jdoe")).thenReturn(null); // disabled: still found by findUser
    assertThat(realm.hasRole(principals, Roles.AGATE_ADMIN.toString())).isFalse();
  }

  private void openSessions() {
    openSession("jdoe");
    openSession("jdoe");
    openSession("jdoe@example.org");
    openSession("other");
    sessionDAO.create(new SimpleSession()); // anonymous
    assertThat(sessionDAO.getActiveSessions()).hasSize(5);
  }

  private void openSession(String principal) {
    Session session = new SimpleSession();
    session.setAttribute(DefaultSubjectContext.PRINCIPALS_SESSION_KEY, new SimplePrincipalCollection(principal, REALM));
    sessionDAO.create(session);
  }

  private void assertOnlyOtherSessionsLeft() {
    List<Object> principals = sessionDAO.getActiveSessions().stream()
        .map(session -> session.getAttribute(DefaultSubjectContext.PRINCIPALS_SESSION_KEY))
        .map(p -> p == null ? "anonymous" : ((PrincipalCollection) p).getPrimaryPrincipal())
        .toList();
    assertThat(principals).containsExactlyInAnyOrder("other", "anonymous");
  }
}
