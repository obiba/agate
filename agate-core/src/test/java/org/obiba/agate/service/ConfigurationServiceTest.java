/*
 * Copyright (c) 2026 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.obiba.agate.service;

import org.apache.shiro.crypto.CryptoException;
import org.apache.shiro.crypto.cipher.AesCipherService;
import org.apache.shiro.lang.codec.CodecSupport;
import org.apache.shiro.lang.codec.Hex;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.obiba.agate.domain.Configuration;
import org.obiba.agate.repository.AgateConfigRepository;
import org.obiba.shiro.crypto.LegacyAesCipherService;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ConfigurationServiceTest {

  private final byte[] secretKey = new AesCipherService().generateNewKey().getEncoded();

  private ConfigurationService configurationService;

  @BeforeEach
  public void init() {
    Configuration configuration = new Configuration();
    configuration.setSecretKey(Hex.encodeToString(secretKey));
    configuration.setSecretKeyJWT("unused");
    AgateConfigRepository repository = mock(AgateConfigRepository.class);
    when(repository.count()).thenReturn(1L);
    when(repository.findAll()).thenReturn(List.of(configuration));
    configurationService = new ConfigurationService(repository, null, null, new MockEnvironment(), null, null);
  }

  @Test
  public void decrypts_authenticated_values() {
    String encrypted = configurationService.encrypt("toto");
    assertEquals("toto", configurationService.decryptUntrusted(encrypted));
    assertEquals("toto", configurationService.decrypt(encrypted));
  }

  @Test
  public void legacy_cipher_is_for_stored_values_only() {
    String legacy = new LegacyAesCipherService().encrypt(CodecSupport.toBytes("toto"), secretKey).toHex();
    assertEquals("toto", configurationService.decrypt(legacy));
    assertThrows(CryptoException.class, () -> configurationService.decryptUntrusted(legacy));
  }

  @Test
  public void rejects_tampered_values() {
    byte[] encrypted = Hex.decode(configurationService.encrypt("toto"));
    encrypted[encrypted.length - 1] ^= 1;
    assertThrows(CryptoException.class, () -> configurationService.decryptUntrusted(Hex.encodeToString(encrypted)));
  }
}
