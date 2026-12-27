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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.obiba.agate.config.Constants;
import org.obiba.agate.domain.Application;
import org.obiba.agate.domain.Configuration;
import org.obiba.agate.repository.ApplicationRepository;
import org.obiba.agate.security.PasswordHasher;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

public class ApplicationSeedTest {

  private final ApplicationRepository repository = mock(ApplicationRepository.class);

  private final ConfigurationService configurationService = mock(ConfigurationService.class);

  private final ApplicationService applicationService = new ApplicationService();

  @BeforeEach
  public void init() {
    ReflectionTestUtils.setField(applicationService, "applicationRepository", repository);
    ReflectionTestUtils.setField(applicationService, "passwordHasher", new PasswordHasher("salt", 1));
    when(configurationService.getConfiguration()).thenReturn(new Configuration());
  }

  @Test
  public void production_applications_reject_the_default_key() {
    assertDefaultKeyAccepted(false, new MockEnvironment());
  }

  @Test
  public void development_applications_accept_the_default_key() {
    MockEnvironment env = new MockEnvironment();
    env.setActiveProfiles(Constants.SPRING_PROFILE_DEVELOPMENT);
    assertDefaultKeyAccepted(true, env);
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  public void production_warns_about_existing_default_keys(CapturedOutput output) {
    Application opal = Application.newBuilder().name("Opal").key(applicationService.hashKey("changeit")).build();
    Application mica = Application.newBuilder().name("Mica").key(applicationService.hashKey("another-key")).build();
    for (Application application : List.of(opal, mica)) {
      application.setNameAsId();
      when(repository.findById(application.getId())).thenReturn(Optional.of(application));
    }
    when(repository.findAll()).thenReturn(List.of(opal, mica));

    new ApplicationSeed(configurationService, applicationService, new MockEnvironment()).onApplicationEvent(null);

    assertTrue(output.getAll().contains("application 'Opal' uses the publicly known default key"));
    assertFalse(output.getAll().contains("application 'Mica' uses"));
  }

  private void assertDefaultKeyAccepted(boolean accepted, MockEnvironment env) {
    new ApplicationSeed(configurationService, applicationService, env).onApplicationEvent(null);

    ArgumentCaptor<Application> seeded = ArgumentCaptor.forClass(Application.class);
    verify(repository, times(3)).insert(seeded.capture());
    List<Application> applications = seeded.getAllValues();
    for (Application application : applications) {
      when(repository.findById(application.getId())).thenReturn(Optional.of(application));
      assertEquals(accepted, applicationService.isValid(application.getId(), "changeit"));
      if (!accepted) assertFalse(applicationService.isValid(application.getId(), ""));
    }
  }
}
