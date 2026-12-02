package life.qbic.datamanager.security.mfa;

import static java.util.Objects.requireNonNull;
import static life.qbic.logging.service.LoggerFactory.logger;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Instant;
import java.util.Optional;
import life.qbic.identity.application.mfa.MfaLoginGuard;
import life.qbic.identity.domain.model.mfa.MfaGateDecision;
import life.qbic.datamanager.views.login.SecondFactorView;
import life.qbic.logging.api.Logger;
import life.qbic.projectmanagement.application.authorization.QbicUserDetails;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * <b>Enforces the second factor on every request, independent of the login configuration (M4-1)</b>
 *
 * <p>The success handler is the intended place to withhold the authentication, but it is only reached
 * if the login filter chain keeps it — and a framework configurer can replace it. That is exactly what
 * happened on the first real deployment: the policy was {@code OPTIONAL}, the account was enrolled, and
 * nothing was asked. A security control must not depend on winning that argument.</p>
 *
 * <p>So the rule is enforced here, on every authenticated request:</p>
 * <ol>
 *   <li>no authenticated principal → pass (login, challenge and anonymous traffic live downstream);</li>
 *   <li>this session already passed the step for that account ({@link MfaSessionState}) → pass, which
 *       is the normal case and costs one session lookup;</li>
 *   <li>a pending login exists → the password produced a session anyway, so strip it and send the user
 *       to the challenge;</li>
 *   <li>otherwise ask {@link MfaLoginGuard} once: {@code Challenge} strips the session and starts the
 *       challenge, {@code GraceExpired} denies, and everything else marks the session satisfied.</li>
 * </ol>
 *
 * <p><b>Why not simply use a success handler only:</b> because "the challenge did not appear" is
 * indistinguishable from "no factor is configured" — the failure mode is silent. A filter that runs on
 * every request makes the property hold no matter which login path created the session, including a
 * future remember-me or a second filter chain.</p>
 *
 * <p>Registered <b>before</b> {@code UsernamePasswordAuthenticationFilter}: on the login POST the
 * freshly created authentication belongs to the success handler, which may withhold it with more
 * context than this filter has.</p>
 *
 * @since 1.0.0
 */
public class MfaChallengeEnforcementFilter extends OncePerRequestFilter {

  private static final Logger log = logger(MfaChallengeEnforcementFilter.class);

  private final MfaLoginGuard loginGuard;

  public MfaChallengeEnforcementFilter(MfaLoginGuard loginGuard) {
    this.loginGuard = requireNonNull(loginGuard, "loginGuard must not be null");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
      FilterChain filterChain) throws ServletException, IOException {

    HttpSession session = request.getSession(false);
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (session == null
        || authentication == null
        || !authentication.isAuthenticated()
        || authentication instanceof AnonymousAuthenticationToken
        || isChallengeOrLoginRequest(request)) {
      filterChain.doFilter(request, response);
      return;
    }

    String userId = userIdOf(authentication);
    if (userId == null || MfaSessionState.satisfies(session, userId)) {
      filterChain.doFilter(request, response);
      return;
    }

    // A pending login belongs to exactly one account. If the session carries one for somebody else,
    // it is a leftover from a login this session has since moved past — the visitor chose "Use a
    // different account" and signed in as somebody new. Acting on it is an identity substitution
    // (MFA-25): the new account's session would be withdrawn and the challenge would be rendered for
    // the old one, so a code from the old account's authenticator establishes the OLD account's login
    // while the visitor believes they are the new one. Nobody who typed B's password must ever end up
    // in A's session.
    //
    // It is dropped rather than remembered, because it cannot be useful any more: the only way this
    // session re-enters the old login is a fresh password authentication for that account, and the
    // success handler (or the branch below) starts a new pending login when that happens.
    //
    // Only a MATCHING pending login makes the session suspect, which is what keeps AUTH-R-01 intact: a
    // password that produced a session for the account whose factor is still pending is still
    // withdrawn here, exactly as before.
    if (discardPendingLoginOfAnotherAccount(session, userId)) {
      log.info(("A pending second factor for another account was found while user %s was "
          + "authenticated; the stale pending login has been discarded and this account is gated on "
          + "its own merits").formatted(userId));
    }

    if (MfaPendingLogin.usableFrom(session, Instant.now()).isPresent()) {
      // The password produced an authenticated session even though a factor is pending. Withdraw it.
      //
      // "Usable" and not merely "present": an expired pending login is a record of a login that was
      // abandoned, and it may not keep answering for this session. {@code SecondFactorView} has always
      // refused an expired one (it uses usableFrom), so reading {@code from()} here made the filter
      // stricter than the page it protects: a session could be withdrawn and redirected to a challenge
      // that then refused to render, with no way forward except a full logout.
      log.warn(("An authenticated session existed while a second factor was pending (user %s); "
          + "the authentication has been withdrawn and the challenge is required")
          .formatted(userId));
      withdraw(session);
      response.sendRedirect(contextPathOf(request) + MfaLoginSuccessHandler.CHALLENGE_PATH);
      return;
    }

    MfaGateDecision decision = loginGuard.decide(userId, Instant.now());
    switch (decision) {
      case MfaGateDecision.Challenge challenge -> {
        log.info("Second factor required for user %s; session withheld at the request boundary"
            .formatted(userId));
        withholdSession(request, session, authentication,
            MfaLoginSuccessHandler.CHALLENGE_PATH, response);
      }
      case MfaGateDecision.EnrolmentDue due -> {
        // Not owed a deadline: the account enrols before any session exists (registration path).
        log.info("Enrolment due for user %s; session withheld at the request boundary"
            .formatted(userId));
        withholdSession(request, session, authentication, MfaLoginSuccessHandler.ENROL_PATH,
            response);
      }
      case MfaGateDecision.GraceExpired expired -> {
        log.info("Login denied for user %s: second-factor grace expired at %s"
            .formatted(userId, expired.graceUntil()));
        withdraw(session);
        response.sendRedirect(
            contextPathOf(request) + MfaLoginSuccessHandler.CHALLENGE_PATH + "?"
                + SecondFactorView.GRACE_EXPIRED_PARAMETER);
      }
      // NotRequired / GraceGranted / GraceActive: this account may use the session. GraceGranted was
      // already persisted by the guard, so it has a deadline from now on.
      default -> {
        MfaSessionState.store(session, userId, Instant.now());
        filterChain.doFilter(request, response);
      }
    }
  }

  /**
   * Drops a pending login that names a different account than the authenticated one.
   *
   * <p>Deliberately age-blind, unlike the withdrawal check below. A record that names another account
   * is not "this session's login, possibly stale" — it describes somebody else and cannot become
   * relevant again, so it is removed whether or not it has expired. The withdrawal check is the other
   * way round: the session's <em>own</em> pending login only justifies withdrawing it while that login
   * is still completable.</p>
   *
   * @param session the current session
   * @param userId  the account the session is currently authenticated as
   * @return {@code true} when a pending login for another account was discarded
   */
  private static boolean discardPendingLoginOfAnotherAccount(HttpSession session, String userId) {
    Optional<MfaPendingLogin> pending = MfaPendingLogin.from(session);
    if (pending.isEmpty() || userId.equals(pending.get().userId())) {
      return false;
    }
    MfaPendingLogin.clear(session);
    return true;
  }

  /**
   * Leaves a pending login behind, withdraws the authentication and sends the user to the step that
   * completes it — the same mechanical pair the success handler performs.
   */
  private static void withholdSession(HttpServletRequest request, HttpSession session,
      Authentication authentication, String target, HttpServletResponse response) throws IOException {
    MfaPendingLogin.store(request,
        new MfaPendingLogin(userIdOf(authentication), emailOf(authentication), Instant.now()));
    withdraw(session);
    response.sendRedirect(contextPathOf(request) + target);
  }

  /** Removes the authentication from the thread and from the session (see the success handler). */
  private static void withdraw(HttpSession session) {
    SecurityContextHolder.clearContext();
    session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
  }

  private static String userIdOf(Authentication authentication) {
    return authentication.getPrincipal() instanceof QbicUserDetails details
        ? details.getUserId()
        : null;
  }

  private static String emailOf(Authentication authentication) {
    return authentication.getPrincipal() instanceof QbicUserDetails details
        ? details.getEmailAddress()
        : "";
  }

  private static boolean isChallengeOrLoginRequest(HttpServletRequest request) {
    String path = request.getRequestURI();
    if (path == null) {
      return false;
    }
    String contextPath = contextPathOf(request);
    // The enrolment page belongs on this list for the same reason as the challenge: it must be
    // reachable while the gate has just decided that no session may exist, and it must not be
    // re-gated on every request or the redirect would loop.
    return path.equals(contextPath + MfaLoginSuccessHandler.CHALLENGE_PATH)
        || path.equals(contextPath + MfaLoginSuccessHandler.ENROL_PATH)
        || path.equals(contextPath + "/login");
  }

  private static String contextPathOf(HttpServletRequest request) {
    String contextPath = request.getContextPath();
    return contextPath == null ? "" : contextPath;
  }
}
