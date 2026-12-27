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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import org.joda.time.DateTime;
import org.obiba.agate.domain.*;
import org.obiba.agate.security.AgateIniRealm;
import org.obiba.agate.security.AgateUserRealm;
import org.obiba.agate.security.Roles;
import org.obiba.agate.service.*;
import org.obiba.agate.validator.EmailValidator;
import org.obiba.agate.web.rest.config.JerseyConfiguration;
import org.obiba.agate.web.rest.security.InvalidApplicationKeyException;
import org.obiba.shiro.authc.HttpAuthorizationToken;
import org.obiba.shiro.realm.ObibaRealm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Public resource for user join requests. Default realm is {@link AgateUserRealm}.
 */
@Component
@Path("/users")
public class UsersPublicResource {

  private static final Logger log = LoggerFactory.getLogger(UsersPublicResource.class);

  private static final String CURRENT_USER_NAME = "_current";

  private static final String[] BUILTIN_PARAMS =
    new String[]{"username", "firstname", "lastname", "application", "email", "locale", "group", "reCaptchaResponse", "g-recaptcha-response", "realm"};

  private final UserService userService;

  private final ApplicationService applicationService;

  private final ConfigurationService configurationService;

  private final RealmConfigService realmConfigService;

  private final ReCaptchaService reCaptchaService;

  private final GroupService groupService;

  private final AgateIniRealm iniRealm;

  @Inject
  public UsersPublicResource(UserService userService,
                             ApplicationService applicationService,
                             ConfigurationService configurationService,
                             RealmConfigService realmConfigService,
                             ReCaptchaService reCaptchaService,
                             GroupService groupService,
                             AgateIniRealm iniRealm) {
    this.userService = userService;
    this.applicationService = applicationService;
    this.configurationService = configurationService;
    this.realmConfigService = realmConfigService;
    this.reCaptchaService = reCaptchaService;
    this.groupService = groupService;
    this.iniRealm = iniRealm;
  }

  @GET
  @Path("/i18n/{locale}.json")
  @Produces("application/json")
  public Response getUserProfileTranslations(@PathParam("locale") String locale) throws IOException {

    JsonNode userProfileTranslations = configurationService.getUserProfileTranslations(locale);

    return Response.ok(userProfileTranslations, "application/json").build();
  }

  @POST
  @Path("/_confirm")
  public Response confirm(@FormParam("key") String key, @FormParam("password") String password) {
    Map<String, String> data = readPasswordKey(key);
    User user = userService.findUser(data.get("username"));

    if (user == null) throw new BadRequestException("User not found");

    if (user.getStatus() != UserStatus.APPROVED) throw new BadRequestException("Invalid user status.");

    // bound to the credentials like the reset key: cannot be used again if the user gets re-approved
    if (!UserService.getPasswordDigest(userService.findUserCredentials(user.getName())).equals(data.get("hash")))
      throw new BadRequestException("Invalid key");

    userService.confirmUser(user, password);

    return Response.ok().build();
  }

  @POST
  @Path("/_forgot_password")
  public Response forgotPassword(@FormParam("username") String username) throws IOException {
    User user = userService.findUser(username);
    if (user == null) user = userService.findUserByEmail(username);
    UserCredentials userCredentials = user != null ? userService.findUserCredentials(user.getName()) : null;

    // same response whether or not the account exists, to prevent account enumeration
    if (user != null && userCredentials != null) userService.resetPassword(user);

    return Response.ok().build();
  }

  @POST
  @Path("/_reset_password")
  public Response resetPassword(@FormParam("key") String key, @FormParam("password") String password) {
    Map<String, String> data = readPasswordKey(key);

    User user = userService.findUser(data.get("username"));

    if (user == null) throw new BadRequestException("User not found");

    UserCredentials userCredentials = userService.findUserCredentials(user.getName());

    if (userCredentials == null) throw new BadRequestException("user has no credentials defined");

    // bind the key to the credentials state it was issued for: once the password has been changed
    // (by this redemption or by any other means) the same key is rejected, so the link is single-use
    if (!UserService.getPasswordDigest(userCredentials).equals(data.get("hash")))
      throw new BadRequestException("Invalid key");

    // same realm, policy and not-changed checks as any other password update
    userService.updateUserPassword(user, password);

    return Response.noContent().build();
  }

  @POST
  @Path("/_join")
  @Consumes("application/x-www-form-urlencoded")
  public Response create(@Context HttpServletRequest request, MultivaluedMap<String, String> formParams) {
    String applicationName = getRequestingApplication(request);

    Configuration config = configurationService.getConfiguration();
    if (!config.isJoinPageEnabled() && Strings.isNullOrEmpty(applicationName)) {
      throw new BadRequestException("Direct self join is not enabled");
    }

    String username = formParams.getFirst("username");
    String firstName = formParams.getFirst("firstname");
    String lastName = formParams.getFirst("lastname");
    String email = formParams.getFirst("email");
    String preferredLanguage = formParams.getFirst("locale");
    String password = formParams.getFirst("password");
    String realm = formParams.getFirst("realm");
    String reCaptchaResponse = formParams.getFirst("g-recaptcha-response");
    String reCaptchaResponse2 = formParams.getFirst("reCaptchaResponse");

    if (email == null || Strings.isNullOrEmpty(email.trim())) throw new BadRequestException("Email cannot be empty");
    email = email.trim();

    if (!EmailValidator.isValid(email)) throw new BadRequestException("Not a valid email address");

    if (!config.getJoinWhitelist().isEmpty()) {
      if (config.getJoinWhitelist().stream().noneMatch(email::endsWith)) {
        throw new ForbiddenException("Not an authorized email address");
      }
    }
    if (!config.getJoinBlacklist().isEmpty()) {
      if (config.getJoinBlacklist().stream().anyMatch(email::endsWith)) {
        throw new ForbiddenException("Not an authorized email address");
      }
    }

    String name = username == null ? null : username.trim().replaceAll(" ", "");

    if (Strings.isNullOrEmpty(name)) {
      if (config.isJoinWithUsername())
        throw new BadRequestException("User name cannot be empty");
      name = email;
    }
    
    if (!reCaptchaService.verify(Strings.isNullOrEmpty(reCaptchaResponse) ? reCaptchaResponse2 : reCaptchaResponse))
      throw new BadRequestException("Invalid reCaptcha response");

    if (CURRENT_USER_NAME.equals(name)) throw new BadRequestException("Reserved user name: " + CURRENT_USER_NAME);

    String userRealm = Strings.isNullOrEmpty(realm) || AgateRealm.AGATE_USER_REALM.getName().equals(realm)
      ? AgateRealm.AGATE_USER_REALM.getName()
      : getSignupRealm(realm, applicationName);

    User user = userService.findUserByEmail(email);

    if (user != null) throw new BadRequestException("Email already in use: " + user.getEmail());

    user = userService.findUser(name);

    int i = 1;
    String originalName = name;
    while (user != null) {
      name = originalName + i;
      user = userService.findUser(name);
      i++;
    }

    // checked on the final name, as the suffix could also make the name of a shiro.ini account
    if (iniRealm.accountExists(name)) throw new BadRequestException("Reserved user name: " + name);

    user = User.newBuilder().name(name).realm(userRealm).role(Roles.AGATE_USER).pending()
      .firstName(firstName).lastName(lastName).email(email).preferredLanguage(preferredLanguage).build();
    // groups are granted below, and only to a join requested by a known application
    user.setGroups(Sets.newHashSet());
    // the only application that can be granted is the requesting one (see below)
    user.setApplications(Sets.newHashSet());
    user.setAttributes(extractAttributes(formParams));

    if (!Strings.isNullOrEmpty(applicationName)) {
      Application application = applicationService.findByIdOrName(applicationName);
      if (application != null) {
        user.getApplications().add(application.getId());
        user.addGroups(getGroupsLinkedTo(application, formParams.get("group")));
        if (!Strings.isNullOrEmpty(password))
          user.setStatus(UserStatus.ACTIVE);
        else if (application.isAutoApproval())
          user.setStatus(UserStatus.APPROVED);
        else
          user.setStatus(UserStatus.PENDING);
        if (application.hasRealmGroups(userRealm)) {
          user.addGroups(Sets.newHashSet(application.getRealmGroups(userRealm)));
        }
      } else {
        user.setStatus(UserStatus.PENDING);
      }
    }

    userService.createUser(user, password, true);

    return Response
      .created(UriBuilder.fromPath(JerseyConfiguration.WS_ROOT).path(UserResource.class).build(user.getId())).build();
  }

  /**
   * Read a key received from an anonymous caller. The response is the same whatever makes the key invalid, so that it
   * reveals nothing about the decryption.
   */
  private Map<String, String> readPasswordKey(String key) {
    try {
      Map<String, String> data = new ObjectMapper()
        .readValue(configurationService.decryptUntrusted(key), new TypeReference<HashMap<String, String>>() {
        });
      if (data.get("username") != null && DateTime.parse(data.get("expire")).isAfterNow()) return data;
    } catch (Exception e) {
      log.debug("Invalid password key", e);
    }
    throw new BadRequestException("Invalid key");
  }

  /**
   * The realm is submitted by the caller and grants its groups: only an active realm open to sign-up can be joined.
   * An application can only use the realms that are offered to it.
   */
  private String getSignupRealm(String realm, String applicationName) {
    RealmConfig realmConfig = realmConfigService.findConfig(realm);
    if (realmConfig == null || !realmConfig.isForSignup() || realmConfig.getStatus() != RealmStatus.ACTIVE)
      throw new BadRequestException("Realm is not available for sign-up");
    if (!Strings.isNullOrEmpty(applicationName) && realmConfigService.findAllRealmsForSignupAndApplication(applicationName)
      .stream().noneMatch(offered -> offered.getName().equals(realmConfig.getName())))
      throw new BadRequestException("Realm is not available for sign-up");
    return realmConfig.getName();
  }

  /**
   * An application can only grant the requested groups that exist and are linked to it: a compromised or
   * misbehaving application cannot grant the groups of another application.
   */
  private Set<String> getGroupsLinkedTo(Application application, List<String> requested) {
    if (requested == null) return Sets.newHashSet();
    Set<String> granted = Sets.newHashSet();
    for (String name : requested) {
      if (Strings.isNullOrEmpty(name)) continue;
      Group group = groupService.findGroup(name);
      if (group != null && (group.getApplications().contains(application.getId())
        || group.getApplications().contains(application.getName())))
        granted.add(group.getName());
      else
        log.warn("Sign-up through {}: group '{}' ignored, it does not exist or is not linked to this application",
          application.getName(), name.replaceAll("\\R", "_")); // submitted value: must not forge log lines
    }
    return granted;
  }

  private Map<String, String> extractAttributes(MultivaluedMap<String, String> params) {
    final Map<String, AttributeConfiguration> attributes = configurationService.getConfiguration().getUserAttributes()
      .stream().collect(Collectors.toMap(AttributeConfiguration::getName, a -> a));
    final Set<String> extraParams = Sets.difference(params.keySet(), Sets.newHashSet(Arrays.asList(BUILTIN_PARAMS)));

    Map<String, String> res = Maps.newHashMap();

    attributes.values().forEach(a -> {
      if (!params.containsKey(a.getName())) {
        if (a.isRequired()) throw new BadRequestException("Missing attribute " + a.getName());
      }
    });

    for (String param : extraParams) {
      List<String> values = params.get(param);

      if (values.size() > 1) {
        throw new BadRequestException("Invalid repeated parameter " + param);
      }

      if (attributes.containsKey(param)) {
        AttributeConfiguration attribute = attributes.get(param);
        res.put(attribute.getName(), getParsedAttribute(attribute, values.get(0)));
      } else {
        res.put(param, params.get(param).get(0));
      }
    }

    res.remove("password");
    return res;
  }

  private String getParsedAttribute(AttributeConfiguration attribute, String value) {
    String parsedValue;

    try {
      switch (attribute.getType()) {
        case INTEGER:
          parsedValue = Integer.valueOf(value).toString();
          break;
        case BOOLEAN:
          parsedValue = Boolean.valueOf(value).toString();
          break;
        case NUMBER:
          parsedValue = Float.valueOf(value).toString();
          break;
        default:
          parsedValue = value;
      }
    } catch (NumberFormatException e) {
      throw new BadRequestException("Invalid value " + value);
    }

    if (attribute.hasValues() && !attribute.getValues().contains(parsedValue)) {
      throw new BadRequestException("Invalid value " + parsedValue);
    }

    return parsedValue;
  }

  protected String getRequestingApplication(HttpServletRequest servletRequest) {
    String appAuthHeader = servletRequest.getHeader(ObibaRealm.APPLICATION_AUTH_HEADER);
    if (appAuthHeader == null) return null;

    HttpAuthorizationToken token = new HttpAuthorizationToken(ObibaRealm.APPLICATION_AUTH_SCHEMA, appAuthHeader);
    if (!applicationService.isValid(token.getUsername(), new String(token.getPassword())))
      throw new InvalidApplicationKeyException();
    return token.getUsername();
  }
}
