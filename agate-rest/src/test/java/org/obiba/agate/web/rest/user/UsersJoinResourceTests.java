/*
 * Copyright (c) 2019 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.obiba.agate.web.rest.user;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.obiba.agate.domain.Application;
import org.obiba.agate.domain.AttributeConfiguration;
import org.obiba.agate.domain.Configuration;
import org.obiba.agate.domain.Group;
import org.obiba.agate.domain.RealmConfig;
import org.obiba.agate.domain.RealmStatus;
import org.obiba.agate.domain.User;
import org.obiba.agate.security.AgateIniRealm;
import org.obiba.agate.service.ApplicationService;
import org.obiba.agate.service.ConfigurationService;
import org.obiba.agate.service.GroupService;
import org.obiba.agate.service.ReCaptchaService;
import org.obiba.agate.service.RealmConfigService;
import org.obiba.agate.service.UserService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

public class UsersJoinResourceTests {

  @InjectMocks
  UsersPublicResource resource;

  @Mock
  private UserService userService;

  @Mock
  private ReCaptchaService reCaptchaService;

  @Mock
  private ConfigurationService configurationService;

  @Mock
  private ApplicationService applicationService;

  @Mock
  private GroupService groupService;

  @Mock
  private RealmConfigService realmConfigService;

  @Mock
  private AgateIniRealm iniRealm;

  @BeforeEach
  public void init() {
    MockitoAnnotations.initMocks(this);

    Configuration conf = new Configuration();
    conf.setUserAttributes(Lists.newArrayList(
        new AttributeConfiguration("att1", AttributeConfiguration.Type.INTEGER, true, Lists.newArrayList())));

    doReturn(conf).when(configurationService).getConfiguration();

    when(reCaptchaService.verify(anyString())).thenReturn(true);

    doAnswer(invocation -> {
      Object[] args = invocation.getArguments();
      ((User) args[0]).setId("id");

      return null;
    }).when(userService).createUser(any(User.class), any(String.class), eq(true));
  }

  @Test
  public void testUsersJoinWithAttributes() {
    HttpServletRequest request = mock(HttpServletRequest.class);

    ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);

    MultivaluedMap<String, String> params = getParameters();
    params.put("att1", Lists.newArrayList("1"));
    params.put("att2", Lists.newArrayList("foo"));

    resource.create(request, params);
    verify(userService).createUser(user.capture(), eq("password"), eq(true));
    assertEquals("id", user.getValue().getId());
    assertEquals("test@localhost.domain", user.getValue().getEmail());
    assertEquals("fr", user.getValue().getPreferredLanguage());
    assertEquals("fn", user.getValue().getFirstName());
    // direct self join: requested groups and applications are not granted
    assertEquals(Sets.newHashSet(), user.getValue().getGroups());
    assertEquals(Sets.newHashSet(), user.getValue().getApplications());
  }

  @Test
  public void testUsersJoinByApplicationGrantsOnlyItsLinkedGroups() {
    HttpServletRequest request = applicationRequest("app");
    Application application = new Application("app", "key");
    application.setNameAsId();
    when(applicationService.findByIdOrName("app")).thenReturn(application);
    when(groupService.findGroup("g1")).thenReturn(Group.newBuilder().name("g1").applications("app").build());
    // linked to another application only: e.g. opal-administrator requested through mica
    when(groupService.findGroup("g2")).thenReturn(Group.newBuilder().name("g2").applications("other").build());

    MultivaluedMap<String, String> params = getParameters();
    params.put("att1", Lists.newArrayList("1"));
    params.put("group", Lists.newArrayList("g1", "g2", "missing"));

    resource.create(request, params);

    ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
    verify(userService).createUser(user.capture(), eq("password"), eq(true));
    assertEquals(Sets.newHashSet("g1"), user.getValue().getGroups());
    assertEquals(Sets.newHashSet("app"), user.getValue().getApplications());
  }

  @Test
  public void testUsersJoinByUnknownApplicationGrantsNoGroup() {
    HttpServletRequest request = applicationRequest("app");
    when(groupService.findGroup("g1")).thenReturn(Group.newBuilder().name("g1").applications("app").build());

    MultivaluedMap<String, String> params = getParameters();
    params.put("att1", Lists.newArrayList("1"));

    resource.create(request, params);

    ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
    verify(userService).createUser(user.capture(), eq("password"), eq(true));
    assertEquals(Sets.newHashSet(), user.getValue().getGroups());
  }

  private HttpServletRequest applicationRequest(String application) {
    HttpServletRequest request = mock(HttpServletRequest.class);
    String credentials = Base64.getEncoder().encodeToString((application + ":key").getBytes(StandardCharsets.UTF_8));
    when(request.getHeader("X-App-Auth")).thenReturn("Basic " + credentials);
    when(applicationService.isValid(application, "key")).thenReturn(true);
    return request;
  }

  @Test
  public void testUsersJoinWithIniAccountName() {
    when(iniRealm.accountExists("administrator")).thenReturn(true);
    MultivaluedMap<String, String> params = getParameters();
    params.put("att1", Lists.newArrayList("1"));
    params.put("username", Lists.newArrayList(" admini strator "));

    BadRequestException exception = assertThrows(BadRequestException.class,
        () -> resource.create(mock(HttpServletRequest.class), params));
    assertThat(exception.getMessage(), Matchers.containsString("Reserved user name"));
    verify(userService, never()).createUser(any(), any(), anyBoolean());
  }

  @Test
  public void testUsersJoinMissingAttribute() {
    HttpServletRequest request = mock(HttpServletRequest.class);

    MultivaluedMap<String, String> params = getParameters();
    params.put("att2", Lists.newArrayList("foo"));

    BadRequestException exception =
        assertThrows(BadRequestException.class, () -> resource.create(request, params));
    assertThat(exception.getMessage(), Matchers.containsString("att1"));
  }

  @Test
  public void testUsersJoinWithRealmForSignup() {
    when(realmConfigService.findConfig("keycloak")).thenReturn(realm(RealmStatus.ACTIVE, true));
    // no password with an external realm
    doAnswer(invocation -> {
      ((User) invocation.getArguments()[0]).setId("id");
      return null;
    }).when(userService).createUser(any(User.class), isNull(), eq(true));

    resource.create(mock(HttpServletRequest.class), getRealmParameters("keycloak"));

    ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
    verify(userService).createUser(user.capture(), isNull(), eq(true));
    assertEquals("keycloak", user.getValue().getRealm());
  }

  @Test
  public void testUsersJoinWithRealmNotForSignup() {
    when(realmConfigService.findConfig("keycloak")).thenReturn(realm(RealmStatus.ACTIVE, false));
    assertRealmRefused("keycloak");
  }

  @Test
  public void testUsersJoinWithInactiveRealm() {
    when(realmConfigService.findConfig("keycloak")).thenReturn(realm(RealmStatus.INACTIVE, true));
    assertRealmRefused("keycloak");
  }

  @Test
  public void testUsersJoinWithUnknownRealm() {
    assertRealmRefused("missing");
  }

  @Test
  public void testUsersJoinWithAgateUserRealm() {
    MultivaluedMap<String, String> params = getParameters();
    params.put("att1", Lists.newArrayList("1"));
    params.put("realm", Lists.newArrayList("agate-user-realm"));

    resource.create(mock(HttpServletRequest.class), params);

    ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
    verify(userService).createUser(user.capture(), eq("password"), eq(true));
    assertEquals("agate-user-realm", user.getValue().getRealm());
  }

  @Test
  public void testUsersJoinByApplicationWithItsRealm() {
    HttpServletRequest request = applicationRequest("app");
    Application application = new Application("app", "key");
    application.setNameAsId();
    RealmConfig keycloak = realm(RealmStatus.ACTIVE, true);
    when(applicationService.findByIdOrName("app")).thenReturn(application);
    when(realmConfigService.findConfig("keycloak")).thenReturn(keycloak);
    when(realmConfigService.findAllRealmsForSignupAndApplication("app")).thenReturn(Lists.newArrayList(keycloak));
    doAnswer(invocation -> {
      ((User) invocation.getArguments()[0]).setId("id");
      return null;
    }).when(userService).createUser(any(User.class), isNull(), eq(true));

    resource.create(request, getRealmParameters("keycloak"));

    ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
    verify(userService).createUser(user.capture(), isNull(), eq(true));
    assertEquals("keycloak", user.getValue().getRealm());
  }

  @Test
  public void testUsersJoinByApplicationWithRealmOfAnotherApplication() {
    HttpServletRequest request = applicationRequest("app");
    // open to sign-up, but not offered to this application
    when(realmConfigService.findConfig("keycloak")).thenReturn(realm(RealmStatus.ACTIVE, true));
    when(realmConfigService.findAllRealmsForSignupAndApplication("app")).thenReturn(Lists.newArrayList());
    assertRealmRefused(request, "keycloak");
  }

  private void assertRealmRefused(String realm) {
    assertRealmRefused(mock(HttpServletRequest.class), realm);
  }

  private void assertRealmRefused(HttpServletRequest request, String realm) {
    BadRequestException exception = assertThrows(BadRequestException.class,
        () -> resource.create(request, getRealmParameters(realm)));
    assertThat(exception.getMessage(), Matchers.containsString("Realm"));
    verify(userService, never()).createUser(any(), any(), anyBoolean());
  }

  private RealmConfig realm(RealmStatus status, boolean forSignup) {
    return RealmConfig.newBuilder().name("keycloak").status(status).forSignup(forSignup).build();
  }

  private MultivaluedMap<String, String> getRealmParameters(String realm) {
    MultivaluedMap<String, String> params = getParameters();
    params.remove("password");
    params.put("att1", Lists.newArrayList("1"));
    params.put("realm", Lists.newArrayList(realm));
    return params;
  }

  private MultivaluedMap<String, String> getParameters() {
    MultivaluedMap<String, String> params = new MultivaluedHashMap<>();
    params.put("username", Lists.newArrayList("un"));
    params.put("firstname", Lists.newArrayList("fn"));
    params.put("lastname", Lists.newArrayList("ln"));
    params.put("email", Lists.newArrayList("test@localhost.domain"));
    params.put("locale", Lists.newArrayList("fr"));
    params.put("application", Lists.newArrayList("app"));
    params.put("group", Lists.newArrayList("g1", "g2"));
    params.put("password", Lists.newArrayList("password"));
    params.put("g-recaptcha-response", Lists.newArrayList("recaptchacode"));
    return params;
  }
}
