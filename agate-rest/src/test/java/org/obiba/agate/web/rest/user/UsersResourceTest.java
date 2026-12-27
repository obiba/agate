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

import jakarta.ws.rs.BadRequestException;
import org.apache.shiro.crypto.CryptoException;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.obiba.agate.domain.User;
import org.obiba.agate.domain.UserCredentials;
import org.obiba.agate.domain.UserStatus;
import org.obiba.agate.service.ConfigurationService;
import org.obiba.agate.service.UserService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class UsersResourceTest {

  @InjectMocks
  private UsersPublicResource usersResource;

  @Mock
  private UserService userService;

  @Mock
  private ConfigurationService configurationService;

  @BeforeEach
  public void init() {
    MockitoAnnotations.initMocks(this);
    User user = User.newBuilder().name("toto").build();
    user.setStatus(UserStatus.APPROVED);
    when(userService.findUser(anyString())).thenReturn(user);
  }

  @Test
  public void testConfirm() {
    mockKey(DateTime.now().plusDays(1), "");
    usersResource.confirm("encryptedKey", "password");
    verify(userService).confirmUser(any(User.class), anyString());
  }

  @Test
  public void testConfirmRejectsExpiredKey() {
    mockKey(DateTime.now().minusMinutes(1), "");
    assertInvalidKey();
  }

  @Test
  public void testConfirmRejectsUsedKey() {
    mockKey(DateTime.now().plusDays(1), "");
    when(userService.findUserCredentials("toto")).thenReturn(new UserCredentials("toto", "password-hash"));
    assertInvalidKey();
  }

  @Test
  public void testConfirmRejectsUserNameOnlyKey() {
    when(configurationService.decryptUntrusted(anyString())).thenReturn("toto");
    assertInvalidKey();
  }

  @Test
  public void testConfirmHidesDecryptionFailure() {
    when(configurationService.decryptUntrusted(anyString())).thenThrow(new CryptoException("bad padding"));
    assertInvalidKey();
  }

  private void assertInvalidKey() {
    BadRequestException e = assertThrows(BadRequestException.class,
      () -> usersResource.confirm("encryptedKey", "password"));
    assertEquals("Invalid key", e.getMessage());
    verify(userService, never()).confirmUser(any(User.class), anyString());
  }

  private void mockKey(DateTime expire, String hash) {
    when(configurationService.decryptUntrusted(anyString())).thenReturn(
      String.format("{\"username\":\"toto\",\"expire\":\"%s\",\"hash\":\"%s\"}", expire, hash));
  }
}
