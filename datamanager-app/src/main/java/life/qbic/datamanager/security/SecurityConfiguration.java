package life.qbic.datamanager.security;

import static com.vaadin.flow.spring.security.VaadinSecurityConfigurer.vaadin;
import static java.util.Objects.requireNonNull;

import com.vaadin.flow.spring.security.VaadinDefaultRequestCache;
import life.qbic.datamanager.views.AppRoutes;
import life.qbic.datamanager.views.login.LoginLayout;
import life.qbic.identity.application.security.QBiCPasswordEncoder;
import life.qbic.identity.application.throttle.AuthAttemptThrottle;
import life.qbic.identity.application.throttle.ClientOriginResolver;
import life.qbic.identity.application.user.IdentityService;
import life.qbic.logging.api.Logger;
import life.qbic.logging.service.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.endpoint.OAuth2AccessTokenResponseClient;
import org.springframework.security.oauth2.client.endpoint.OAuth2AuthorizationCodeGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.client.RestClient;

@EnableWebSecurity
@Configuration
public class SecurityConfiguration {

  private static final Logger log = LoggerFactory.logger(SecurityConfiguration.class);

  final VaadinDefaultRequestCache defaultRequestCache;
  private final IdentityService identityService;
  private final AuthAttemptThrottle authAttemptThrottle;
  private final ClientOriginResolver clientOriginResolver;

  /**
   * Held directly, not injected.
   *
   * <p>{@link #passwordEncoder()} is a {@code @Bean} on <em>this</em> class, so injecting a
   * {@code PasswordEncoder} back into the constructor makes the configuration bean depend on a bean
   * it creates. Spring Boot 4 prohibits circular references by default, and the application fails to
   * start with "the dependencies of some of the beans in the application context form a cycle:
   * securityConfiguration".</p>
   *
   * <p>Constructing it here is honest rather than a workaround: it is a stateless value with no
   * collaborators, and {@link QBiCPasswordEncoder} is exactly what the bean method returns.</p>
   */
  private final PasswordEncoder passwordEncoder = new QBiCPasswordEncoder();

  @Value("${routing.registration.oidc.orcid.endpoint}")
  String registrationOrcidEndpoint;

  @Value("${routing.registration.error.pending-email-verification}")
  String emailConfirmationEndpoint;

  @Value("${server.servlet.context-path}")
  String contextPath;

  public SecurityConfiguration(
      @Autowired VaadinDefaultRequestCache defaultRequestCache,
      @Autowired IdentityService identityService,
      @Autowired AuthAttemptThrottle authAttemptThrottle,
      @Autowired ClientOriginResolver clientOriginResolver) {
    this.defaultRequestCache = requireNonNull(defaultRequestCache,
        "defaultRequestCache must not be null");
    this.identityService = requireNonNull(identityService);
    this.authAttemptThrottle = requireNonNull(authAttemptThrottle,
        "authAttemptThrottle must not be null");
    this.clientOriginResolver = requireNonNull(clientOriginResolver,
        "clientOriginResolver must not be null");
  }

  @Bean
  public SecurityFilterChain vaadinSecurityFilterChain(HttpSecurity http) {
    http.requestCache(c -> c.requestCache(defaultRequestCache));

    http.authorizeHttpRequests(v -> v
        .requestMatchers(
            "/oauth2/authorization/orcid",
            "/oauth2/code/**",
            "/link/**",
            "/images/*.png")
        .permitAll()
        // Profile pictures are served by a Spring MVC controller outside the Vaadin
        // stream mechanism, so the path must be explicitly authorized. Any authenticated
        // user may read any avatar (the controller is the authority for that policy).
        .requestMatchers("/profile-pictures/**")
        .authenticated()
    );

    http.oauth2Login(oauth2 ->
        oauth2.loginPage("/login")
            .permitAll()
            .defaultSuccessUrl("/")
            .successHandler(authenticationSuccessHandler())
            .failureHandler(oauth2AuthenticationFailureHandler())
            .tokenEndpoint(token -> token
                .accessTokenResponseClient(accessTokenResponseClient())));

    /*
     * Only the session cookies are cleared here; the redirect target is set on loginView above.
     *
     * The cookie names are Tomcat's defaults. They are deleted explicitly as well as invalidated
     * because a browser that has been handed a JSESSIONID will keep sending a stale one after
     * logout, and each fresh session then drags an orphaned cookie along.
     */
    http.logout(logout -> logout
        .invalidateHttpSession(true)
        .clearAuthentication(true)
        .deleteCookies("JSESSIONID", "remember-me"));

    // Server-side throttling for the password login (AUTH-NFR-03, #1682).
    //
    // Registered BEFORE UsernamePasswordAuthenticationFilter, because a throttled attempt must be
    // rejected before any password work happens — a check after verification is too late to save the
    // work and cannot make the response cheap. Counting failed attempts is done separately, by
    // AuthAttemptEventListener, on Spring's authentication events.
    //
    // The failure handler is deliberately the same one the form login would use, so a throttled
    // attempt produces the identical "Incorrect username or password" screen. A distinct "too many
    // attempts" message would tell an attacker their target is real (decision B4).
    http.addFilterBefore(loginThrottleFilter(), UsernamePasswordAuthenticationFilter.class);

    // {@code loginView}'s SECOND argument is the logout success URL, not a login detail.
    //
    // This used to be "/login?logout=true", and nothing in LoginLayout ever read that query
    // parameter, so signing out landed on a bare login form: it read as "you are still inside the
    // application" and offered no way forward except to sign back in. It now lands on the landing
    // page, which is the product page and carries the sign-in control if the reader wants it back.
    //
    // The destination MUST be set here and cannot be set with http.logout(...).logoutSuccessUrl():
    // VaadinSecurityConfigurer.customizeLogout calls configurer.logoutSuccessHandler(...) during
    // http.build(), i.e. after our configuration lambda has run, so it overwrites whatever target
    // was set earlier. Measured while chasing this: a logoutSuccessUrl on http.logout was silently
    // discarded and the request still went to /login?logout=true.
    //
    // Built from contextPath because this is a server-side redirect issued outside Vaadin's
    // router -- there is no route class to resolve here, so the prefix has to be applied by hand.
    // AppRoutes.LANDING, not a literal, so the route and this redirect cannot drift.
    http.with(vaadin(), vaadin -> vaadin
        .loginView(LoginLayout.class, contextPath + "/" + AppRoutes.LANDING));
    return http.build();
  }

  /**
   * Provides an OAuth2 access token response client that explicitly uses the JDK HTTP client.
   * <p>
   * This is necessary because the openbis-api dependency bundles Jetty 9 classes in a fat JAR,
   * which causes Spring Framework's auto-detection to select JettyClientHttpRequestFactory.
   * Spring Framework 7 expects Jetty 12 API, so the bundled Jetty 9 leads to a
   * NoSuchMethodError at runtime. By explicitly configuring the JDK HTTP client, we bypass
   * the faulty auto-detection.
   * <p>
   * The RestClient must also be configured with the same message converters and error handler
   * that Spring Security's default RestClient uses, otherwise the OAuth2 token response
   * deserialization will be incomplete (e.g. additionalParameters will be null).
   */
  @Bean
  public OAuth2AccessTokenResponseClient<OAuth2AuthorizationCodeGrantRequest> accessTokenResponseClient() {
    var restClient = RestClient.builder()
        .requestFactory(new JdkClientHttpRequestFactory())
        .configureMessageConverters(converters -> {
          converters.addCustomConverter(new FormHttpMessageConverter());
          converters.addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter());
        })
        .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
        .build();
    var client = new RestClientAuthorizationCodeTokenResponseClient();
    client.setRestClient(restClient);
    return client;
  }

  @Bean
  public PasswordEncoder passwordEncoder() {
    // A separate instance from the field above, deliberately. This bean is what Spring Boot injects
    // into the DaoAuthenticationProvider it derives from the UserDetailsService; the field exists
    // only so this class never has to inject a bean it defines itself.
    return new QBiCPasswordEncoder();
  }

  /**
   * Rejects a throttled login attempt before any password work is done.
   *
   * <p>The constant-work hook performs one derivation on the rejection path, so a throttled attempt
   * is not observably faster than a wrong password — otherwise the throttle itself signals that the
   * address exists.</p>
   */
  private LoginThrottleFilter loginThrottleFilter() {
    SimpleUrlAuthenticationFailureHandler failureHandler =
        new SimpleUrlAuthenticationFailureHandler("/login?error");
    return new LoginThrottleFilter(authAttemptThrottle, clientOriginResolver, failureHandler,
        // One real derivation against the same well-formed stand-in the login path uses for an
        // account with no password. It must be well-formed PBKDF2 (iterations:salt:hash) — a bcrypt
        // string would throw here instead of deriving, making the rejection measurably faster.
        address -> passwordEncoder.matches(UserDetailsServiceImpl.NO_PASSWORD,
            UserDetailsServiceImpl.NO_PASSWORD));
  }

  /**
   * Logs the actual OAuth2 authentication failure before redirecting to the login page.
   * <p>
   * Without this, Spring Security's default failure handler silently redirects and the
   * exception details are lost — making it impossible to diagnose OAuth2 issues.
   */
  private AuthenticationFailureHandler oauth2AuthenticationFailureHandler() {
    var handler = new SimpleUrlAuthenticationFailureHandler(
        "/login?errorOauth2=true&error");
    return (request, response, exception) -> {
      log.error("OAuth2 authentication failed: %s".formatted(exception.getMessage()), exception);
      handler.onAuthenticationFailure(request, response, exception);
    };
  }

  private AuthenticationSuccessHandler authenticationSuccessHandler() {
    requireNonNull(registrationOrcidEndpoint, "openIdRegistrationEndpoint must not be null");
    var storedRequestAwareOidcAuthenticationSuccessHandler = new StoredRequestAwareOidcAuthenticationSuccessHandler(
        registrationOrcidEndpoint, emailConfirmationEndpoint, identityService);
    storedRequestAwareOidcAuthenticationSuccessHandler.setRequestCache(defaultRequestCache);
    return storedRequestAwareOidcAuthenticationSuccessHandler;
  }
}
