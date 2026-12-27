/*
 * Copyright (c) 2019 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.obiba.agate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.eventbus.EventBus;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.mockito.Spy;
import org.obiba.agate.security.PasswordHasher;
import org.obiba.agate.domain.Configuration;
import org.obiba.agate.domain.User;
import org.obiba.agate.domain.UserCredentials;
import org.obiba.agate.domain.UserStatus;
import org.obiba.agate.event.UserApprovedEvent;
import org.obiba.agate.event.UserDisabledEvent;
import org.obiba.agate.event.UserJoinedEvent;
import org.obiba.agate.repository.RealmConfigRepository;
import org.obiba.agate.repository.UserCredentialsRepository;
import org.obiba.agate.repository.UserRepository;
import org.springframework.core.env.Environment;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class UserServiceTest {

  @InjectMocks
  private UserService userService;

  @Mock
  private UserCredentialsRepository userCredentialsRepository;

  @Mock
  private UserRepository userRepository;

  @Mock
  private Environment environment;

  @Mock
  private EventBus eventBus;

  @Mock
  private ConfigurationService configurationService;

  @Mock
  private RealmConfigRepository realmConfigRepository;

  @Spy
  private PasswordHasher passwordHasher = new PasswordHasher("salt", 1);

  @BeforeEach
  public void init() {
    MockitoAnnotations.initMocks(this);
    when(environment.containsProperty(anyString())).thenReturn(true);
    when(environment.getProperty(matches(".*salt"), any(Class.class))).thenReturn("salt");
    when(environment.getProperty(matches(".*terations"), any(Class.class))).thenReturn(1);

    Configuration conf = new Configuration();

    doReturn(conf).when(configurationService).getConfiguration();
  }

  @Test
  public void testPasswordPattern() {
    assertFalse(UserService.PWD_PATTERN.matcher("").matches());
    assertFalse(UserService.PWD_PATTERN.matcher("password").matches());
    assertFalse(UserService.PWD_PATTERN.matcher("PASSWORD").matches());
    assertFalse(UserService.PWD_PATTERN.matcher("12345678").matches());
    assertFalse(UserService.PWD_PATTERN.matcher("@#$%^&+=!-").matches());
    assertFalse(UserService.PWD_PATTERN.matcher("P@0rd").matches());
    assertTrue(UserService.PWD_PATTERN.matcher("P@ssw0rd").matches());
    assertTrue(UserService.PWD_PATTERN.matcher("Pa$$w0rd").matches());
  }

  @Test
  public void testPasswordDigest() {
    String digest = UserService.getPasswordDigest(new UserCredentials("toto", "hash"));
    assertFalse(digest.isEmpty());
    assertFalse(digest.contains("hash"));
    assertEquals(digest, UserService.getPasswordDigest(new UserCredentials("toto", "hash")));
    assertNotEquals(digest, UserService.getPasswordDigest(new UserCredentials("toto", "other-hash")));
  }

  @Test
  public void testPasswordDigestWithoutCredentials() {
    assertEquals("", UserService.getPasswordDigest(null));
    assertEquals("", UserService.getPasswordDigest(new UserCredentials("toto", null)));
  }

  @Test
  public void testConfirmationKeyExpiresAndIsBoundToCredentials() throws Exception {
    User user = User.newBuilder().name("toto").build();
    userService.sendConfirmationEmail(new UserApprovedEvent(user));

    ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
    verify(configurationService).encrypt(key.capture());
    JsonNode data = new ObjectMapper().readTree(key.getValue());
    assertEquals("toto", data.get("username").asText());
    assertEquals("", data.get("hash").asText());
    DateTime expire = DateTime.parse(data.get("expire").asText());
    assertTrue(expire.isAfterNow() && expire.isBefore(DateTime.now().plusDays(8)));
  }

  @Test
  public void testUserConfirmation() {
    User user = User.newBuilder().name("toto").active().build();
    userService.confirmUser(user, "P@ssw0rd");
    assertTrue(user.getStatus() == UserStatus.ACTIVE);
  }

  @Test
  public void testSavePublishesJoinEvent() {
    User user = User.newBuilder().name("toto").pending().build();
    userService.createUser(user, null);
    verify(eventBus).post(any(UserJoinedEvent.class));
  }

  @Test
  public void testSavePublishesApprovedEvent() {
    User user = User.newBuilder().name("toto").build();
    user.setStatus(UserStatus.APPROVED);
    userService.createUser(user, null);
    verify(eventBus).post(any(UserApprovedEvent.class));
  }

  @Test
  public void testDisablingActiveUserPublishesDisabledEvent() {
    updateStatusOfActiveUser(UserStatus.INACTIVE);
    verify(eventBus).post(any(UserDisabledEvent.class));
  }

  @Test
  public void testSavingActiveUserDoesNotPublishDisabledEvent() {
    updateStatusOfActiveUser(UserStatus.ACTIVE);
    verify(eventBus, never()).post(any(UserDisabledEvent.class));
  }

  @Test
  public void testRemoveInactiveUsersPublishesDisabledEvent() {
    User user = User.newBuilder().name("toto").active().build();
    when(userRepository.findByRoleAndLastLoginLessThan(anyString(), any())).thenReturn(List.of(user));
    userService.removeInactiveUsers();
    assertEquals(UserStatus.INACTIVE, user.getStatus());
    verify(eventBus).post(any(UserDisabledEvent.class));
  }

  private void updateStatusOfActiveUser(UserStatus status) {
    User stored = activeUser();
    when(userRepository.findById("toto")).thenReturn(Optional.of(stored));
    userService.updateUserStatus(activeUser(), status);
    assertEquals(status, stored.getStatus());
  }

  private User activeUser() {
    User user = User.newBuilder().name("toto").active().build();
    user.setRealm("agate-user-realm");
    user.setId("toto");
    user.setCreatedDate(DateTime.now());
    user.setVersion(1L);
    return user;
  }
}
