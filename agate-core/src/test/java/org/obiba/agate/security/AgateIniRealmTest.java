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

import org.apache.shiro.subject.PrincipalCollection;
import org.apache.shiro.subject.SimplePrincipalCollection;
import org.junit.jupiter.api.Test;
import org.obiba.agate.domain.AgateRealm;

import static org.junit.jupiter.api.Assertions.*;

class AgateIniRealmTest {

  private static final String ADMIN = Roles.AGATE_ADMIN.toString();

  private final AgateIniRealm realm = new AgateIniRealm();

  @Test
  void iniAccountGetsItsRoles() {
    PrincipalCollection principals = new SimplePrincipalCollection("administrator", realm.getName());

    assertTrue(realm.hasRole(principals, ADMIN));
    assertTrue(realm.hasRole(principals, Roles.AGATE_USER.toString()));
  }

  @Test
  void namesakeFromAnotherRealmGetsNothing() {
    PrincipalCollection principals =
        new SimplePrincipalCollection("administrator", AgateRealm.AGATE_USER_REALM.getName());

    assertFalse(realm.hasRole(principals, ADMIN));
    assertFalse(realm.hasRole(principals, Roles.AGATE_USER.toString()));
    assertNull(realm.doGetAuthorizationInfo(principals));
  }
}
