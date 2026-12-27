/*
 * Copyright (c) 2019 OBiBa. All rights reserved.
 *
 * This program and the accompanying materials
 * are made available under the terms of the GNU Public License v3.0.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package org.obiba.agate.web.rest.ticket;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.obiba.agate.domain.Ticket;
import org.obiba.agate.domain.User;
import org.obiba.agate.service.ConfigurationService;
import org.obiba.agate.service.NoSuchUserException;
import org.obiba.agate.service.TicketService;
import org.obiba.agate.service.TokenUtils;
import org.obiba.agate.service.UserService;
import org.obiba.agate.web.rest.security.AuthorizationValidator;
import org.obiba.agate.web.rest.security.InvalidUserApplicationException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

public class TicketResourceTest {

  private static final String TOKEN = "a.b.c";

  @InjectMocks
  private TicketResource ticketResource;

  @Mock
  private TicketService ticketService;

  @Mock
  private UserService userService;

  @Mock
  private TokenUtils tokenUtils;

  @Mock
  private ConfigurationService configurationService;

  @Mock
  private AuthorizationValidator authorizationValidator;

  @Mock
  private HttpServletRequest request;

  private final User user = new User("toto", "realm1");

  @BeforeEach
  public void init() {
    MockitoAnnotations.openMocks(this);
    Ticket ticket = new Ticket();
    ticket.setUsername("toto");
    when(ticketService.getTicket(TOKEN)).thenReturn(ticket);
    when(authorizationValidator.validateApplication("auth")).thenReturn("mica");
  }

  @Test
  public void validateAcceptsActiveUser() {
    when(userService.findActiveUser("toto")).thenReturn(user);
    assertEquals(200, ticketResource.validate(request, TOKEN, "auth").getStatus());
  }

  @Test
  public void disabledUserIsRejected() {
    assertThrows(NoSuchUserException.class, () -> ticketResource.validate(request, TOKEN, "auth"));
    assertThrows(NoSuchUserException.class, () -> ticketResource.getUsername(request, TOKEN, "auth"));
  }

  @Test
  public void validateRejectsUserWithoutAccessToApplication() {
    when(userService.findActiveUser("toto")).thenReturn(user);
    doThrow(new InvalidUserApplicationException()).when(authorizationValidator).validateApplication(request, user, "mica");
    assertThrows(InvalidUserApplicationException.class, () -> ticketResource.validate(request, TOKEN, "auth"));
  }
}
