package life.qbic.datamanager.security.mfa

import jakarta.servlet.FilterChain
import jakarta.servlet.ServletRequest
import jakarta.servlet.ServletResponse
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.context.HttpSessionSecurityContextRepository
import spock.lang.Specification

import java.time.Duration
import java.time.Instant

/**
 * <b>The enforcement filter must not replace one account's session with another account's challenge
 * (MFA-25, second hole).</b>
 *
 * <p>The round-1 fix made {@code MfaLoginSuccessHandler} discard stale login state on a fresh password
 * success. It did not help, for a reason that is invisible from that class:
 * {@code VaadinSecurityConfigurer.init()} overwrites the form-login success handler with its own during
 * {@code build()}, so the application's handler never runs in production. Nothing clears the stale
 * state, nothing stores the session marker on the allow path, and the <em>filter</em> is the only
 * second-factor control that is actually in the chain.</p>
 *
 * <p>The sequence these cases reproduce is the one from the field report:</p>
 * <ol>
 *   <li>Account A has a factor. The filter withholds A's session and leaves {@code pending = A}.</li>
 *   <li>A's challenge is abandoned by following "Use a different account", a plain link to
 *       {@code /login}. Nothing clears the session.</li>
 *   <li>Account B has no factor. B's password creates a fully authenticated session — and, because the
 *       application's handler never ran, no session marker was stored either.</li>
 *   <li>The next request carries B's authentication and the stale {@code pending = A}.</li>
 * </ol>
 *
 * <p>On the unfixed filter, step 4 withdraws B's authentication and redirects to A's challenge, where a
 * code from A's authenticator completes the login <em>as A</em>. The first case below fails there.</p>
 *
 * @see MfaChallengeEnforcementFilter
 */
class MfaAccountSwitchEnforcementSpec extends Specification {

    static final String CONTEXT_PATH = "/app"
    static final Duration GRACE = Duration.ofHours(48)
    static final ProtectedSecret SECRET =
            ProtectedSecret.ofBase64(Base64.encoder.encodeToString(new byte[32]))

    static final String ACCOUNT_A = "u-a"
    static final String EMAIL_A = "alice@example.org"
    static final String ACCOUNT_B = "u-b"
    static final String EMAIL_B = "bob@example.org"

    FakeFactors factors = new FakeFactors()
    FakeGraces graces = new FakeGraces()

    /** A real session, because the whole defect is about what survives in it between two logins. */
    Map<String, Object> attributes = [:]

    HttpServletRequest request = Mock()
    HttpSession session = Mock()
    RecordingResponse response = new RecordingResponse()
    RecordingChain chain = new RecordingChain()

    def setup() {
        SecurityContextHolder.clearContext()
        attributes.clear()
        response.clearRedirects()
        chain.reset()

        session.getAttribute(_) >> { String name -> attributes[name] }
        session.setAttribute(_, _) >> { String name, Object value -> attributes[name] = value }
        session.removeAttribute(_) >> { String name -> attributes.remove(name) }

        request.getContextPath() >> CONTEXT_PATH
        request.getSession() >> session
        request.getSession(false) >> session

        // A has a factor, B does not: the pair from the field report.
        factors.save(SecondFactor.enrolTotp(ACCOUNT_A, SECRET, "Alice's phone", Instant.now()))
    }

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    // ------------------------------------------------------- the reported sequence, at the boundary

    def "B's authenticated session is not replaced by A's challenge (identity substitution)"() {
        given: "A presents the correct password and the gate decides a factor is due"
        authenticateAs(ACCOUNT_A, EMAIL_A)
        filterFor().doFilter(request, response, chain)

        and: "the challenge is what A got, and A's identity is the only thing left in the session"
        response.redirects == [CONTEXT_PATH + "/login/second-factor"]
        pendingLoginOf() == ACCOUNT_A
        SecurityContextHolder.context.authentication == null
        chain.ranWith == null

        and: "A follows 'Use a different account', a plain link to /login: nothing clears the session"
        response.clearRedirects()
        chain.reset()

        and: "B signs in successfully. No marker was stored, because the app handler never ran."
        authenticateAs(ACCOUNT_B, EMAIL_B)

        when: "B's first request reaches the enforcement filter"
        filterFor().doFilter(request, response, chain)

        then: "B is NOT sent to A's challenge — a code from A's phone must never establish A"
        response.redirects.isEmpty()

        and: "B keeps the session B's password earned"
        chain.ranWith != null
        SecurityContextHolder.context.authentication != null

        and: "the stale pending login is gone, so the challenge cannot be completed as A"
        pendingLoginOf() == null

        and: "the session is marked for B, the account that actually authenticated"
        sessionStateOf() == ACCOUNT_B
    }

    def "an enrolled B is challenged on B's own merits, never handed A's identity"() {
        given: "A is mid-challenge"
        authenticateAs(ACCOUNT_A, EMAIL_A)
        filterFor().doFilter(request, response, chain)
        response.clearRedirects()
        chain.reset()

        and: "B is enrolled too, and authenticates with no session marker"
        factors.save(SecondFactor.enrolTotp(ACCOUNT_B, SECRET, "Bob's phone", Instant.now()))
        authenticateAs(ACCOUNT_B, EMAIL_B)

        when:
        filterFor().doFilter(request, response, chain)

        then: "B is challenged, and the redirect is the only thing that happened"
        response.redirects == [CONTEXT_PATH + "/login/second-factor"]
        chain.ranWith == null
        SecurityContextHolder.context.authentication == null

        and: "the pending login names B, so B's code completes B's login and nobody else's"
        pendingLoginOf() == ACCOUNT_B
    }

    // ------------------------------------------------------- what must not regress

    def "the same account's pending login is still enforced, so the fix opens no hole" () {
        given: "A's challenge is pending and an authenticated session for A exists beside it"
        attributes[MfaPendingLogin.SESSION_ATTRIBUTE] =
                new MfaPendingLogin(ACCOUNT_A, EMAIL_A, Instant.now())
        authenticateAs(ACCOUNT_A, EMAIL_A)

        when:
        filterFor().doFilter(request, response, chain)

        then: "A's session is withdrawn exactly as before: that is AUTH-R-01"
        response.redirects == [CONTEXT_PATH + "/login/second-factor"]
        chain.ranWith == null
        attributes[HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY] == null
        SecurityContextHolder.context.authentication == null
    }

    def "an expired pending login does not suppress a genuine challenge"() {
        given: "A abandoned the challenge more than five minutes ago"
        attributes[MfaPendingLogin.SESSION_ATTRIBUTE] =
                new MfaPendingLogin(ACCOUNT_A, EMAIL_A, Instant.now().minus(Duration.ofMinutes(6)))

        and: "A comes back with a fresh password, again with no marker"
        authenticateAs(ACCOUNT_A, EMAIL_A)

        when:
        filterFor().doFilter(request, response, chain)

        then: "the gate is asked and a required account is challenged as usual"
        response.redirects == [CONTEXT_PATH + "/login/second-factor"]
        chain.ranWith == null
    }

    def "an EXPIRED pending login for another account does not block the account that just signed in"() {
        // The same switch as the first case, but across the five-minute lifetime: A abandoned the
        // challenge long enough ago that the pending login is dead. It must not still be able to
        // withdraw B's session, and it must not be mistaken for identity confusion either.
        given: "A's pending login expired while the challenge was abandoned"
        attributes[MfaPendingLogin.SESSION_ATTRIBUTE] =
                new MfaPendingLogin(ACCOUNT_A, EMAIL_A, Instant.now().minus(Duration.ofMinutes(6)))

        and: "B signs in with a factor-free account"
        authenticateAs(ACCOUNT_B, EMAIL_B)

        when:
        filterFor().doFilter(request, response, chain)

        then: "B proceeds, and is marked as the account this session belongs to"
        response.redirects.isEmpty()
        chain.ranWith != null
        pendingLoginOf() == null
        sessionStateOf() == ACCOUNT_B
    }

    // ------------------------------------------------------- helpers

    private MfaChallengeEnforcementFilter filterFor(boolean owesGrace = true) {
        new MfaChallengeEnforcementFilter(
                new MfaLoginGuard(factors, graces, new MfaPolicy(MfaPolicyMode.OPTIONAL.name(), GRACE, ""),
                        { String ignored -> owesGrace } as GraceEligibility))
    }

    private void authenticateAs(String userId, String email) {
        def user = new life.qbic.projectmanagement.application.authorization.User(
                userId, "Test User", userId, email, "hash", true, null, null)
        SecurityContextHolder.context.authentication =
                UsernamePasswordAuthenticationToken.authenticated(new QbicUserDetails(user, []), null, [])
    }

    private String pendingLoginOf() {
        def value = attributes[MfaPendingLogin.SESSION_ATTRIBUTE]
        return value instanceof MfaPendingLogin ? ((MfaPendingLogin) value).userId() : null
    }

    private String sessionStateOf() {
        def value = attributes[MfaSessionState.SESSION_ATTRIBUTE]
        return value instanceof MfaSessionState ? ((MfaSessionState) value).userId() : null
    }

    /** Records redirects instead of mocking them, so assertions cannot be confounded by scoping. */
    static final class RecordingResponse implements HttpServletResponse {

        final List<String> redirects = []

        void clearRedirects() {
            redirects.clear()
        }

        @Override
        void sendRedirect(String location) {
            redirects << location
        }

        @Override
        void sendRedirect(String location, int sc, boolean clearBuffer) {
            redirects << location
        }

        // Everything else is unused by the filter under test.
        @Override void addCookie(jakarta.servlet.http.Cookie cookie) { }
        @Override boolean containsHeader(String name) { false }
        @Override String encodeURL(String url) { url }
        @Override String encodeRedirectURL(String url) { url }
        @Override void sendError(int sc, String msg) { }
        @Override void sendError(int sc) { }
        @Override void setDateHeader(String name, long date) { }
        @Override void addDateHeader(String name, long date) { }
        @Override void setHeader(String name, String value) { }
        @Override void addHeader(String name, String value) { }
        @Override void setIntHeader(String name, int value) { }
        @Override void addIntHeader(String name, int value) { }
        @Override void setStatus(int sc) { }
        @Override int getStatus() { 200 }
        @Override String getHeader(String name) { null }
        @Override Collection<String> getHeaders(String name) { [] }
        @Override Collection<String> getHeaderNames() { [] }
        @Override String getCharacterEncoding() { null }
        @Override String getContentType() { null }
        @Override jakarta.servlet.ServletOutputStream getOutputStream() { null }
        @Override java.io.PrintWriter getWriter() { null }
        @Override void setCharacterEncoding(String charset) { }
        @Override void setContentLength(int len) { }
        @Override void setContentLengthLong(long len) { }
        @Override void setContentType(String type) { }
        @Override void setBufferSize(int size) { }
        @Override int getBufferSize() { 0 }
        @Override void flushBuffer() { }
        @Override void resetBuffer() { }
        @Override boolean isCommitted() { false }
        @Override void reset() { redirects.clear() }
        @Override void setLocale(Locale loc) { }
        @Override Locale getLocale() { Locale.ENGLISH }
    }

    static final class RecordingChain implements FilterChain {

        ServletRequest ranWith = null

        void reset() {
            ranWith = null
        }

        @Override
        void doFilter(ServletRequest request, ServletResponse response) {
            ranWith = request
        }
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
        List<MfaGrace> findActiveWithOutstandingReminder(Instant now) {
            stored.values().findAll { it.graceUntil().isAfter(now) }
        }

        @Override
        void markDueReminderSent(String userId, Instant now) {
        }

        @Override
        void markFinalReminderSent(String userId, Instant now) {
        }
    }
}
