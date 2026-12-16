package life.qbic.datamanager.security.mfa

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpSession
import life.qbic.identity.application.mfa.GraceEligibility
import life.qbic.identity.application.mfa.MfaLoginGuard
import life.qbic.identity.application.mfa.MfaPolicy
import life.qbic.identity.domain.model.mfa.MfaGrace
import life.qbic.identity.domain.model.mfa.MfaPolicyMode
import life.qbic.identity.domain.model.mfa.ProtectedSecret
import life.qbic.identity.domain.model.mfa.SecondFactor
import life.qbic.identity.domain.repository.MfaGraceRepository
import life.qbic.identity.domain.repository.SecondFactorRepository
import life.qbic.projectmanagement.application.authorization.QbicUserDetails
import org.springframework.security.authentication.AnonymousAuthenticationToken
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import spock.lang.Specification

import java.time.Duration
import java.time.Instant

/**
 * <b>Enforcement that does not depend on the login configuration (M4-1).</b>
 *
 * <p>This filter is what makes the requirement hold even when a framework configurer replaces the
 * success handler — which is exactly what happened on the first deployment: policy {@code OPTIONAL},
 * account enrolled, nothing asked.</p>
 */
class MfaChallengeEnforcementFilterSpec extends Specification {

    /**
     * A cut-off far enough in the past that every account in these tests counts as pre-existing, so a
     * {@code REQUIRED} posture behaves exactly as it did when an unset cut-off meant "everyone is
     * eligible". Kept explicit because the policy now refuses to start without it: the property is the
     * only thing separating "was already here" from "signed up under the rule", and the tests below are
     * about the window itself, not about who is owed one ({@code UserGraceEligibilitySpec} owns that).
     */
    private static final String GRACE_CUTOFF = "2020-01-01T00:00:00Z"

    static final String CONTEXT_PATH = "/app"
    static final Duration GRACE = Duration.ofHours(48)
    static final ProtectedSecret SECRET =
            ProtectedSecret.ofBase64(Base64.encoder.encodeToString(new byte[32]))

    FakeFactors factors = new FakeFactors()
    FakeGraces graces = new FakeGraces()

    HttpServletRequest request = Mock()
    HttpServletResponse response = Mock()
    HttpSession session = Mock()
    FilterChain chain = Mock()

    def setup() {
        request.getContextPath() >> CONTEXT_PATH
        request.getSession(false) >> session
        request.getSession() >> session
        // Session attributes are left unstubbed on purpose: a Mock returns null, and a catch-all stub
        // in setup() takes precedence over the per-test one, which silently turns every challenge into
        // a pass-through.
    }

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    private MfaChallengeEnforcementFilter filterFor(MfaPolicyMode mode, boolean owesGrace = true) {
        new MfaChallengeEnforcementFilter(
                new MfaLoginGuard(factors, graces, new MfaPolicy(mode.name(), GRACE, GRACE_CUTOFF),
                        { String ignored -> owesGrace } as GraceEligibility))
    }

    // ---------------------------------------------------------------- the challenge

    def "an enrolled account under OPTIONAL is challenged at the request boundary"() {
        given: "the success handler did not run — the scenario that broke on the first deployment"
        factors.save(SecondFactor.enrolTotp("u-1", SECRET, "iPhone", Instant.now()))
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.OPTIONAL).doFilter(request, response, chain)

        then: "the session is withheld and the identity is remembered for the challenge"
        1 * session.setAttribute(MfaPendingLogin.SESSION_ATTRIBUTE, { MfaPendingLogin p ->
            p.userId() == "u-1" && p.email() == "ada@example.org"
        })
        1 * session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
        1 * response.sendRedirect(CONTEXT_PATH + "/login/second-factor")
        0 * chain.doFilter(_, _)
        SecurityContextHolder.context.authentication == null
    }

    def "an authenticated session that coexists with a pending factor is withdrawn"() {
        given:
        session.getAttribute(MfaPendingLogin.SESSION_ATTRIBUTE) >>
                new MfaPendingLogin("u-1", "ada@example.org", Instant.now())
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.OFF).doFilter(request, response, chain)

        then:
        1 * session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
        1 * response.sendRedirect(CONTEXT_PATH + "/login/second-factor")
        0 * chain.doFilter(_, _)
    }

    def "an expired grace window denies and says why"() {
        given:
        graces.stored["u-1"] = MfaGrace.start("u-1", Instant.now().minus(Duration.ofDays(10)), GRACE)
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then: "the session is signed out and the user is told why"
        1 * session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
        1 * response.sendRedirect(CONTEXT_PATH + "/login/second-factor?graceExpired")
        0 * chain.doFilter(_, _)
        SecurityContextHolder.context.authentication == null
    }

    // ---------------------------------------------------------------- enrolment due (registration path)

    def "an account that is not owed a window is sent to enrolment, with no session"() {
        given: "a new account under REQUIRED: no factor, no deadline to count down"
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED, false).doFilter(request, response, chain)

        then: "the same mechanical pair as the challenge, aimed at the enrolment page"
        1 * session.setAttribute(MfaPendingLogin.SESSION_ATTRIBUTE, { MfaPendingLogin p ->
            p.userId() == "u-1" && p.email() == "ada@example.org"
        })
        1 * session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
        1 * response.sendRedirect(CONTEXT_PATH + "/login/enrol")
        0 * chain.doFilter(_, _)
        SecurityContextHolder.context.authentication == null
    }

    def "the enrolment page itself is not re-gated, or the redirect would loop"() {
        given: "the request arrives at the page the filter just redirected to"
        request.getRequestURI() >> (CONTEXT_PATH + "/login/enrol")
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED, false).doFilter(request, response, chain)

        then:
        1 * chain.doFilter(request, response)
        0 * response.sendRedirect(_)
    }

    def "a registrant arriving under REQUIRED is stopped by the real eligibility adapter"() {
        given: "no injected stub — the account record and the cut-off decide, as in the deployment"
        // A real UUID, not the "u-1" the other cases use: the adapter answers "eligible" for an id it
        // cannot parse, by design, so a non-UUID here would exercise the conservative fallback instead
        // of the rule under test.
        def registrantId = "3f1a7c2e-0b6d-4a51-9c8e-2d7f4b6a1c33"
        def user = life.qbic.identity.domain.model.User.create(
                life.qbic.identity.domain.model.FullName.from("Ada Lovelace"),
                life.qbic.identity.domain.model.EmailAddress.from("ada@example.org"),
                "ada", life.qbic.identity.domain.model.EncryptedPassword.from(
                        "a-very-Secur3-pass".toCharArray()))
        def storage = new RegistrantStorage(user: user)
        def policy = new MfaPolicy(MfaPolicyMode.REQUIRED.name(), GRACE,
                Instant.now().minus(Duration.ofDays(1)).toString())
        def filter = new MfaChallengeEnforcementFilter(new MfaLoginGuard(factors, graces, policy,
                new life.qbic.identity.application.mfa.UserGraceEligibility(
                        new EligibleUserRepository(storage), policy)))
        authenticateAs(registrantId)

        when: "the request boundary is reached with a valid first factor"
        request.getRequestURI() >> (CONTEXT_PATH + "/projects")
        filter.doFilter(request, response, chain)

        then: "the account registered after the flip, so it must enrol before it has a session"
        response.sendRedirect(CONTEXT_PATH + "/login/enrol")
        0 * chain.doFilter(_, _)
        graces.stored.isEmpty()
        SecurityContextHolder.context.authentication == null
    }

    def "an enrolment-due account gets no grace row written"() {
        given:
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED, false).doFilter(request, response, chain)

        then: "nothing persisted, so nothing can expire and no lockout can follow"
        graces.stored.isEmpty()
        0 * chain.doFilter(_, _)
    }

    // ---------------------------------------------------------------- the pass-throughs

    def "a session that already passed the step is not asked again"() {
        given:
        factors.save(SecondFactor.enrolTotp("u-1", SECRET, "iPhone", Instant.now()))
        session.getAttribute(MfaSessionState.SESSION_ATTRIBUTE) >>
                new MfaSessionState("u-1", Instant.now())
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then: "one session lookup, no database work on every request"
        1 * chain.doFilter(request, response)
        0 * response.sendRedirect(_)
    }

    def "a session marked for another account does not satisfy this one"() {
        given:
        factors.save(SecondFactor.enrolTotp("u-1", SECRET, "iPhone", Instant.now()))
        session.getAttribute(MfaSessionState.SESSION_ATTRIBUTE) >>
                new MfaSessionState("someone-else", Instant.now())
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then:
        1 * response.sendRedirect(CONTEXT_PATH + "/login/second-factor")
        0 * chain.doFilter(_, _)
    }

    def "an unenrolled account under OPTIONAL proceeds and is marked"() {
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.OPTIONAL).doFilter(request, response, chain)

        then:
        1 * session.setAttribute(MfaSessionState.SESSION_ATTRIBUTE, _)
        1 * chain.doFilter(request, response)
        0 * response.sendRedirect(_)
    }

    def "REQUIRED grants and persists a window, then marks the session"() {
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then:
        1 * chain.doFilter(request, response)
        graces.stored["u-1"] != null
        graces.stored["u-1"].graceUntil() == graces.stored["u-1"].startedAt().plus(GRACE)
    }

    def "an unauthenticated request is never redirected in a loop"() {
        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then:
        1 * chain.doFilter(request, response)
        0 * response.sendRedirect(_)
    }

    def "an anonymous authentication does not count as authenticated"() {
        given:
        SecurityContextHolder.context.authentication = new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"))

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then:
        1 * chain.doFilter(request, response)
    }

    def "the challenge and login paths are exempt, so the user can actually get there"() {
        given:
        factors.save(SecondFactor.enrolTotp("u-1", SECRET, "iPhone", Instant.now()))
        request.getRequestURI() >> uri
        authenticateAs("u-1")

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then:
        1 * chain.doFilter(request, response)
        0 * response.sendRedirect(_)

        where:
        uri << [CONTEXT_PATH + "/login/second-factor", CONTEXT_PATH + "/login"]
    }

    def "a request without a session passes through"() {
        given:
        request.getSession(false) >> null

        when:
        filterFor(MfaPolicyMode.REQUIRED).doFilter(request, response, chain)

        then:
        1 * chain.doFilter(request, response)
    }

    // ---------------------------------------------------------------- helpers

    private void authenticateAs(String userId) {
        def user = new life.qbic.projectmanagement.application.authorization.User(
                userId, "Ada Example", "ada", "ada@example.org", "hash", true, null, null)
        SecurityContextHolder.context.authentication =
                UsernamePasswordAuthenticationToken.authenticated(new QbicUserDetails(user, []), null, [])
    }

    static class FakeFactors implements SecondFactorRepository {
        final List<SecondFactor> stored = []

        @Override
        SecondFactor save(SecondFactor factor) {
            stored << factor
            return factor
        }

        @Override
        Optional<SecondFactor> findById(long id) {
            Optional.empty()
        }

        @Override
        List<SecondFactor> findAllByUserId(String userId) {
            stored.findAll { it.userId() == userId }
        }

        @Override
        List<SecondFactor> findActiveByUserId(String userId) {
            stored.findAll { it.userId() == userId && it.isActive() }
        }

        @Override
        boolean hasActiveFactor(String userId) {
            !findActiveByUserId(userId).isEmpty()
        }
    }

    static class FakeGraces implements MfaGraceRepository {
        final Map<String, MfaGrace> stored = [:]

        @Override
        Optional<MfaGrace> findByUserId(String userId) {
            Optional.ofNullable(stored[userId])
        }

        @Override
        MfaGrace startIfAbsent(MfaGrace candidate) {
            if (!stored.containsKey(candidate.userId())) {
                stored[candidate.userId()] = candidate
            }
            return stored[candidate.userId()]
        }

        @Override
        List<life.qbic.identity.domain.model.mfa.MfaGrace> findActiveWithOutstandingReminder(
                Instant now) {
            stored.values().findAll { it.graceUntil().isAfter(now) }
        }

        @Override
        void markDueReminderSent(String userId, Instant now) {
            // Not modelled: these specs are about the login decision, not about the reminder job.
        }

        @Override
        void markFinalReminderSent(String userId, Instant now) {
            // Not modelled: see markDueReminderSent.
        }
    }
}


/** Minimal user storage for the adapter test: answers with one account, whatever id is asked for. */
class RegistrantStorage implements life.qbic.identity.domain.repository.UserDataStorage {

    life.qbic.identity.domain.model.User user

    @Override
    Optional<life.qbic.identity.domain.model.User> findUserById(
            life.qbic.identity.domain.model.UserId id) {
        return Optional.ofNullable(user)
    }

    @Override
    List<life.qbic.identity.domain.model.User> findUsersByEmailAddress(
            life.qbic.identity.domain.model.EmailAddress emailAddress) {
        return user == null ? [] : [user]
    }

    @Override
    void save(life.qbic.identity.domain.model.User u) {
    }

    @Override
    List<life.qbic.identity.domain.model.User> findAllActiveUsers() {
        return []
    }

    @Override
    Optional<life.qbic.identity.domain.model.User> findUserByUserName(String userName) {
        return Optional.ofNullable(user)
    }

    @Override
    List<life.qbic.identity.domain.model.User> queryActiveUsersWithFilter(String filter,
            org.springframework.data.domain.Pageable pageable) {
        return []
    }

    @Override
    Optional<life.qbic.identity.domain.model.User> findByOidcIdEqualsAndOidcIssuerEquals(
            String oidcId, String oidcIssuer) {
        return Optional.empty()
    }
}

/** Reaches the protected constructor so the spec does not inherit the process-wide singleton. */
class EligibleUserRepository extends life.qbic.identity.domain.repository.UserRepository {

    EligibleUserRepository(life.qbic.identity.domain.repository.UserDataStorage storage) {
        super(storage)
    }
}
