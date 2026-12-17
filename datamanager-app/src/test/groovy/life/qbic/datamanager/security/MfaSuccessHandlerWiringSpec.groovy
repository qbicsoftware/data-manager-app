package life.qbic.datamanager.security

import org.springframework.context.support.StaticApplicationContext
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder
import org.springframework.security.config.ObjectPostProcessor
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer
import org.springframework.security.config.annotation.web.configurers.FormLoginConfigurer
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AuthenticationSuccessHandler
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import life.qbic.datamanager.security.mfa.MfaLoginSuccessHandler
import life.qbic.identity.application.mfa.GraceEligibility
import life.qbic.identity.application.mfa.MfaLoginGuard
import life.qbic.identity.application.mfa.MfaPolicy
import life.qbic.identity.domain.model.mfa.MfaGrace
import life.qbic.identity.domain.model.mfa.MfaPolicyMode
import life.qbic.identity.domain.model.mfa.SecondFactor
import life.qbic.identity.domain.repository.MfaGraceRepository
import life.qbic.identity.domain.repository.SecondFactorRepository
import java.time.Duration
import java.time.Instant
import com.vaadin.flow.spring.security.VaadinDefaultRequestCache
import spock.lang.Specification

/**
 * <b>The MFA success handler must actually be the one the password filter calls.</b>
 *
 * <p>This is the spec whose absence cost a whole QA round. {@code MfaLoginSuccessHandler} was
 * registered with {@code http.formLogin(form -> form.successHandler(...))} after the Vaadin configurer,
 * and its own comment claimed that ordering made it "the last word on the success handler". It did not:
 * Spring stores configurers in a {@code LinkedHashMap} and runs their {@code init()} at {@code build()},
 * so {@code VaadinSecurityConfigurer.init()} — which unconditionally overwrites the form-login success
 * handler with its own — won a race the comment believed it had already won.</p>
 *
 * <p>The consequence was not a redirect bug. With the handler dead, nothing ever cleared the stale
 * {@code MfaPendingLogin} on a fresh password success, which is the identity substitution reported as
 * MFA-25, and nothing ever wrote the session marker on the allow path. The handler's own specs all
 * passed, because they call {@code onAuthenticationSuccess} directly and never ask whether the
 * application hands that handler to the filter.</p>
 *
 * <p>These cases build a real {@link HttpSecurity}, let a configurer that behaves like Vaadin's run for
 * real, and then inspect the {@link UsernamePasswordAuthenticationFilter} inside the built chain. That
 * is the only assertion that fails when the handler is configured but ignored.</p>
 *
 * @see SecurityConfiguration
 */
class MfaSuccessHandlerWiringSpec extends Specification {

  /**
   * A real handler instance, because the wiring is asserted by identity: the point of the spec is
   * that this very object is the one the filter holds, not merely one of the right type. Its
   * collaborators are stubs — how it decides is covered by its own specs; this one is about whether
   * production ever calls it.
   */
  MfaLoginSuccessHandler mfaHandler = new MfaLoginSuccessHandler(
      new MfaLoginGuard(new FakeFactors(), new FakeGraces(),
          new MfaPolicy(MfaPolicyMode.OPTIONAL.name(), Duration.ofHours(48), ""),
          { String ignored -> true } as GraceEligibility),
      new VaadinDefaultRequestCache())

  def "the application's second-factor handler is the one the password filter calls"() {
    given: "a security builder configured the way SecurityConfiguration configures it"
    def http = newHttpSecurity()

    when:
    def chain = configureAsProduction(http)

    then: "the login filter uses the MFA handler, not the framework's replacement"
    handlerIn(chain).is(mfaHandler)
  }

  def "registering the handler after the framework configurer is not enough on its own"() {
    // Pins the trap itself, so the next reader cannot "simplify" the fix back into the broken form.
    // This is the arrangement the code used to have: with(framework) then formLogin(successHandler),
    // with a comment asserting that this order wins. It loses.
    given:
    def http = newHttpSecurity()

    when: "the handler is registered in the old order, without the guarding configurer"
    http.with(new FrameworkLikeConfigurer(), { c -> c.loginPage = "/login" })
    http.formLogin({ f -> f.successHandler(mfaHandler) })
    def chain = http.build()

    then: "the framework's handler wins and the application's handler is silently dropped"
    !handlerIn(chain).is(mfaHandler)
  }

  // ------------------------------------------------------------------ helpers

  private SecurityFilterChain configureAsProduction(HttpSecurity http) {
    SecurityConfiguration.configureLoginChain(http,
        { h -> h.with(new FrameworkLikeConfigurer(), { c -> c.loginPage = "/login" }) },
        mfaHandler)
    return http.build()
  }

  private static AuthenticationSuccessHandler handlerIn(SecurityFilterChain chain) {
    def filter = chain.filters.find { it instanceof UsernamePasswordAuthenticationFilter }
    assert filter != null, "no UsernamePasswordAuthenticationFilter in the built chain"
    return ((UsernamePasswordAuthenticationFilter) filter).successHandler
  }

  private static HttpSecurity newHttpSecurity() {
    ObjectPostProcessor<Object> identity = new ObjectPostProcessor<Object>() {
      @Override
      def <O> O postProcess(O object) { return object }
    }
    def authBuilder = new AuthenticationManagerBuilder(identity)
    def http = new HttpSecurity(identity, authBuilder, [:])

    // The minimum a unit spec must supply for form-login to initialise. Without these, build() fails
    // inside Spring Security rather than reaching the assertion.
    http.setSharedObject(org.springframework.context.ApplicationContext, new StaticApplicationContext())
    // form-login calls permitAll() internally, which asserts an authorizeHttpRequests registry exists.
    http.authorizeHttpRequests({ r -> r.anyRequest().permitAll() })
    http.setSharedObject(PathPatternRequestMatcher.Builder, PathPatternRequestMatcher.withDefaults())
    return http
  }

  /**
   * <b>Stands in for {@code VaadinSecurityConfigurer}.</b>
   *
   * <p>Only the one behaviour that matters here is reproduced: on {@code init()} it applies
   * {@code formLogin} and sets a success handler of its own, overwriting whatever the application
   * registered earlier. The real class does exactly this when a login view is configured — see
   * {@code VaadinSecurityConfigurer.init()}.</p>
   *
   * <p>Using a stand-in rather than the real configurer keeps this a unit spec: the real one needs
   * {@code RequestUtil}, {@code AuthenticationContext} and {@code NavigationAccessControl} beans, which
   * would mean booting a Spring context for a property that is decided entirely by configurer
   * ordering.</p>
   */
  static class FrameworkLikeConfigurer
      extends AbstractHttpConfigurer<FrameworkLikeConfigurer, HttpSecurity> {

    String loginPage
    AuthenticationSuccessHandler ownHandler = new AuthenticationSuccessHandler() {
      @Override
      void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
          org.springframework.security.core.Authentication authentication) { }
    }

    @Override
    void init(HttpSecurity http) {
      if (loginPage != null) {
        http.formLogin({ f ->
          f.loginPage(loginPage).successHandler(ownHandler)
        })
      }
    }
  }

  /** Minimal stores: the guard is the real class, so it needs real repositories. */
  static class FakeFactors implements SecondFactorRepository {
    final List<SecondFactor> stored = []

    @Override SecondFactor save(SecondFactor factor) { stored << factor; return factor }
    @Override Optional<SecondFactor> findById(long id) { Optional.empty() }
    @Override List<SecondFactor> findAllByUserId(String userId) { stored.findAll { it.userId() == userId } }
    @Override List<SecondFactor> findActiveByUserId(String userId) { stored.findAll { it.userId() == userId && it.isActive() } }
    @Override boolean hasActiveFactor(String userId) { !findActiveByUserId(userId).isEmpty() }
  }

  static class FakeGraces implements MfaGraceRepository {
    final Map<String, MfaGrace> stored = [:]

    @Override Optional<MfaGrace> findByUserId(String userId) { Optional.ofNullable(stored[userId]) }
    @Override MfaGrace startIfAbsent(MfaGrace candidate) {
      stored.computeIfAbsent(candidate.userId()) { candidate }
    }
    @Override List<MfaGrace> findActiveWithOutstandingReminder(Instant now) {
      stored.values().findAll { it.graceUntil().isAfter(now) }
    }
    @Override void markDueReminderSent(String userId, Instant now) { }
    @Override void markFinalReminderSent(String userId, Instant now) { }
  }
}
