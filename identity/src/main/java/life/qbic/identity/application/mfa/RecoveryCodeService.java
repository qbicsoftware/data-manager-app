package life.qbic.identity.application.mfa;

import static java.util.Objects.requireNonNull;
import static life.qbic.logging.service.LoggerFactory.logger;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;
import life.qbic.identity.application.throttle.AuthAttemptThrottle;
import life.qbic.identity.domain.model.mfa.MfaAuditEvent;
import life.qbic.identity.domain.model.mfa.RecoveryCodeEncoder;
import life.qbic.identity.domain.repository.RecoveryCodeRepository;
import life.qbic.logging.api.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>Recovery codes: generate once, redeem once, never reconstructable (AUTH-R-03)</b>
 *
 * <p>This is the path out of the most common lockout — a lost or replaced phone — without a support
 * ticket, and without a permanent exemption anywhere in the login path (ADR 0011 B1).</p>
 *
 * <p><b>Regeneration retires the previous set in the same transaction.</b> Generating a new set and
 * invalidating the old one in two units of work would leave a window where both sets work, or a crash
 * where neither does; the writes therefore live in {@link RecoveryCodeIssuance}, one transaction per
 * attempt, and this class only decides how many attempts to make.</p>
 *
 * <p><b>Redemption never says why it failed.</b> Unknown code, already used, retired set: all report
 * the same "not accepted" (AUTH-NFR-03), because the alternatives distinguish "this code existed" from
 * "this code did not", which is exactly what an attacker wants to learn.</p>
 *
 * @since 1.0.0
 */
@Service
public class RecoveryCodeService {

  private static final Logger log = logger(RecoveryCodeService.class);

  /**
   * How often a generation is attempted before the failure is reported to the caller.
   *
   * <p>Three attempts, not more: a deadlock is a transient collision between two short transactions,
   * so it clears as soon as one of them commits. The user is waiting on the UI thread for this, and a
   * fourth or fifth attempt only lengthens the moment during which the page looks frozen.</p>
   */
  static final int MAX_GENERATION_ATTEMPTS = 3;

  private final RecoveryCodeRepository recoveryCodeRepository;
  private final RecoveryCodeEncoder recoveryCodeEncoder;
  private final AuthAttemptThrottle throttle;
  private final MfaAuditTrail auditTrail;
  private final RecoveryCodeIssuance issuance;

  @Autowired
  public RecoveryCodeService(RecoveryCodeRepository recoveryCodeRepository,
      RecoveryCodeEncoder recoveryCodeEncoder, AuthAttemptThrottle throttle,
      MfaAuditTrail auditTrail, RecoveryCodeIssuance issuance) {
    this.recoveryCodeRepository = requireNonNull(recoveryCodeRepository,
        "recoveryCodeRepository must not be null");
    this.recoveryCodeEncoder = requireNonNull(recoveryCodeEncoder,
        "recoveryCodeEncoder must not be null");
    this.throttle = requireNonNull(throttle, "throttle must not be null");
    this.auditTrail = requireNonNull(auditTrail, "auditTrail must not be null");
    this.issuance = requireNonNull(issuance, "issuance must not be null");
  }

  /**
   * Generates a fresh set and retires every unused code of the previous one.
   *
   * <p><b>A deadlock is retried, and the retry has to be here, not inside the transaction.</b> The
   * transaction lives in {@link RecoveryCodeIssuance}, so each attempt starts a new one; retrying
   * after a {@code PessimisticLockingFailureException} in the same transaction would re-run the
   * statement against a session that is already marked rollback-only. Only lock-acquisition failures
   * are retried — a duplicate key or a closed connection is not a collision and must be reported.</p>
   *
   * <p>Read {@link RecoveryCodeIssuance} for why that transaction is READ COMMITTED and why the
   * account lock is still needed on top of it.</p>
   *
   * @param userId the account
   * @param now    the generation instant
   * @return the plaintext codes, to be shown exactly once
   */
  public RecoveryCodeSet generate(String userId, Instant now) {
    requireNonNull(userId, "userId must not be null");
    requireNonNull(now, "now must not be null");

    PessimisticLockingFailureException lastFailure = null;
    for (int attempt = 1; attempt <= MAX_GENERATION_ATTEMPTS; attempt++) {
      try {
        return issuance.issue(userId, now);
      } catch (PessimisticLockingFailureException e) {
        lastFailure = e;
        // No codes in the message: this is a lock report, not a recovery-code report.
        log.warn("Recovery-code generation for user %s lost a lock (attempt %d of %d): %s"
            .formatted(userId, attempt, MAX_GENERATION_ATTEMPTS, e.getClass().getSimpleName()));
        if (attempt == MAX_GENERATION_ATTEMPTS || !backOff(attempt)) {
          break;
        }
      }
    }
    throw lastFailure;
  }

  /**
   * Waits a short, growing, jittered moment before the next attempt.
   *
   * <p>Jitter on purpose: the two transactions that collided are leaving the database at
   * approximately the same time, and identical back-off periods would line them up again.</p>
   *
   * @return {@code false} if the thread was interrupted, in which case retrying must stop
   */
  private boolean backOff(int attempt) {
    try {
      Thread.sleep(ThreadLocalRandom.current().nextLong(5L, 25L) * attempt);
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /**
   * Redeems a presented code.
   *
   * <p>The account is not an input: the code is looked up by its hash, which is what makes this usable
   * by someone who cannot log in. The lookup-and-consume is atomic in the repository, so two
   * simultaneous submissions of the same code cannot both succeed.</p>
   *
   * @param presentedCode the code the user typed, in any of the accepted shapes
   * @param now           the instant of redemption
   * @return {@code true} if the code was unused and unretired; it has then been spent
   */
  @Transactional
  public boolean redeem(String presentedCode, Instant now) {
    requireNonNull(presentedCode, "presentedCode must not be null");
    requireNonNull(now, "now must not be null");
    String hash;
    try {
      hash = recoveryCodeEncoder.hash(presentedCode);
    } catch (IllegalArgumentException e) {
      // Wrong length or a character outside the alphabet: a failed attempt, not an error to surface.
      return false;
    }
    boolean redeemed = recoveryCodeRepository.consumeIfUsable(hash, now).isPresent();
    if (redeemed) {
      // No user id here on purpose: the code is the only identifier available, and logging which
      // account it belonged to would require resolving it just to write a log line.
      log.info("A recovery code was redeemed");
    } else {
      log.warn("A recovery code was refused (unknown, already used, or retired)");
    }
    return redeemed;
  }

  /**
   * Redeems a code presented at the login challenge, where the account is already known.
   *
   * <p>Same uniform refusal as {@link #redeem}, plus one rule that only exists on this path: the code
   * must belong to the account that is mid-login. A code from another account must neither
   * authenticate nor be spent — burning a stranger's code would be a denial of service against
   * someone who may still need it.</p>
   *
   * @param userId        the account whose password was already verified
   * @param presentedCode the code the user typed
   * @param now           the instant of redemption
   * @return {@code true} if the code belonged to that account, was unused, and has now been spent
   */
  @Transactional
  public Redemption redeemFor(String userId, String presentedCode, Instant now) {
    requireNonNull(userId, "userId must not be null");
    requireNonNull(presentedCode, "presentedCode must not be null");
    requireNonNull(now, "now must not be null");

    // Same budget as the authenticator code, deliberately. A recovery code is twelve characters from
    // a 32-symbol alphabet (~2^60) and stays valid until redeemed, so it is the *more* attractive
    // secret to guess at, and the first version of the MFA-68 fix left exactly this path unguarded.
    // One bucket, not two: separate buckets would let an attacker spend five of each per window
    // against the same login (MFA-68 follow-up).
    if (throttle.recordAttempt(AuthAttemptThrottle.Scope.SECOND_FACTOR, userId, now)
        == AuthAttemptThrottle.Decision.THROTTLED) {
      log.warn("Recovery-code redemption refused for user %s: attempt limit reached"
          .formatted(userId));
      return new Redemption(Outcome.THROTTLED, throttle.blockDuration(
          AuthAttemptThrottle.Scope.SECOND_FACTOR));
    }

    String hash;
    try {
      hash = recoveryCodeEncoder.hash(presentedCode);
    } catch (IllegalArgumentException e) {
      // Wrong length or a character outside the alphabet: a failed attempt, already counted above.
      return new Redemption(Outcome.REJECTED, null);
    }
    boolean redeemed = recoveryCodeRepository
        .consumeIfUsableForUser(hash, userId, now)
        .isPresent();
    if (redeemed) {
      // The account is in again: its allowance starts over.
      throttle.onSuccess(AuthAttemptThrottle.Scope.SECOND_FACTOR, userId);
      log.info("A recovery code was redeemed at the login challenge for user %s"
          .formatted(userId));
      // AUTH-R-04, recovery use. The break-glass path being used is exactly the event a support team
      // wants to see afterwards: it means the primary factor was unavailable.
      auditTrail.succeeded(userId, MfaAuditEvent.Event.RECOVERY_CODE_REDEEMED, null, null, now);
      return new Redemption(Outcome.REDEEMED, null);
    }
    log.warn("A recovery code was refused at the login challenge for user %s".formatted(userId));
    // Refusals are recorded too: a burst against one account is a guess attempt (see MfaAuditEvent).
    auditTrail.rejected(userId, MfaAuditEvent.Event.RECOVERY_CODE_REDEEMED, null, null, now);
    return new Redemption(Outcome.REJECTED, null);
  }

  /**
   * Why a redemption ended as it did.
   *
   * <p>{@link #REDEEMED} and {@link #REJECTED} stay deliberately indistinguishable in the response —
   * unknown, already used, retired and belonging-to-someone-else all report {@code REJECTED}
   * (AUTH-NFR-03). {@link #THROTTLED} is the exception, and it is a deliberate one.</p>
   *
   * <h3>Why the throttle is the one outcome the user is told about</h3>
   * <p>Hiding it protects nothing here. Reaching the limit requires the correct password for this
   * account, so the caller already knows the account exists — the enumeration oracle the uniform
   * response defends against is not in play. Meanwhile the cost of silence is high and falls entirely
   * on the legitimate user: they sit on a challenge page typing codes that can no longer succeed,
   * being told each time that the code was wrong. That is the difference between a rate limit and a
   * dead end.</p>
   *
   * <p>The rule that a throttled response must be indistinguishable (AUTH-NFR-03, throttle Rule 2)
   * still holds where it was written for: the password login and the resend flows, which are reachable
   * anonymously. This path is not.</p>
   *
   * @param outcome    what happened
   * @param retryAfter how long the block lasts, when {@code outcome == THROTTLED}; else {@code null}
   */
  public record Redemption(Outcome outcome, Duration retryAfter) {

    public Redemption {
      requireNonNull(outcome, "outcome must not be null");
    }

    public boolean redeemed() {
      return outcome == Outcome.REDEEMED;
    }

    public boolean throttled() {
      return outcome == Outcome.THROTTLED;
    }
  }

  /** The three answers a redemption can give. */
  public enum Outcome {
    /** The code belonged to the account, was unused, and has now been spent. */
    REDEEMED,
    /** Refused, for any of the reasons the response must not distinguish (AUTH-NFR-03). */
    REJECTED,
    /** The account has used up its attempts in the current window. */
    THROTTLED
  }

  /**
   * @param userId the account
   * @return how many codes are still usable, for the "N codes left" hint (M3-3)
   */
  public long remaining(String userId) {
    requireNonNull(userId, "userId must not be null");
    return recoveryCodeRepository.countUsableByUserId(userId);
  }
}
