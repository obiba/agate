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

import jakarta.inject.Inject;

import com.google.common.collect.Lists;
import org.obiba.agate.config.Constants;
import org.obiba.agate.domain.Application;
import org.obiba.agate.domain.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ApplicationSeed implements ApplicationListener<ContextRefreshedEvent> {

  private static final Logger log = LoggerFactory.getLogger(ApplicationSeed.class);

  private static final String DEFAULT_KEY = "changeit";

  private final ConfigurationService configurationService;

  private final ApplicationService applicationService;

  private final Environment env;

  @Inject
  public ApplicationSeed(ConfigurationService configurationService, ApplicationService applicationService, Environment env) {
    this.configurationService = configurationService;
    this.applicationService = applicationService;
    this.env = env;
  }

  @Override
  public void onApplicationEvent(ContextRefreshedEvent contextRefreshedEvent) {
    Configuration config = configurationService.getConfiguration();
    if (!isDevProfile()) {
      warnDefaultKeys();
      if (config.isApplicationsSeeded()) return;
    }
    save(Application.newBuilder().name("Amber").description("The data collection application.")
        .key(seedKey()).redirectURI("http://localhost:3030/oauth/agate/callback").build());
    save(Application.newBuilder().name("Opal").description("The data storage application.")
        .key(seedKey()).redirectURI("http://localhost:8080").build());
    save(Application.newBuilder().name("Mica").description("The study catalogue application.")
        .key(seedKey()).redirectURI("http://localhost:8082").build());
    config.setApplicationsSeeded(true);
    configurationService.save(config);
  }

  /**
   * The default key is public: outside of development the applications are seeded without a key, which rejects any
   * credentials until an administrator sets one.
   */
  private String seedKey() {
    return isDevProfile() ? applicationService.hashKey(DEFAULT_KEY) : null;
  }

  /**
   * Earlier versions seeded the applications with the default key in production as well.
   */
  private void warnDefaultKeys() {
    for (Application application : applicationService.findAll()) {
      if (applicationService.isValid(application.getId(), DEFAULT_KEY))
        log.warn("SECURITY: application '{}' uses the publicly known default key, anyone can act on its behalf. "
          + "Change its key in the Agate administration, and in the application settings.", application.getName());
    }
  }

  private boolean isDevProfile() {
    return Lists.newArrayList(env.getActiveProfiles()).contains(Constants.SPRING_PROFILE_DEVELOPMENT);
  }

  private void save(Application application) {
    if(applicationService.findByName(application.getName().toLowerCase()) == null &&
        applicationService.findByName(application.getName()) == null) {
      try {
        applicationService.save(application);
      } catch(Exception e) {
        // ignore
      }
    }
  }
}
