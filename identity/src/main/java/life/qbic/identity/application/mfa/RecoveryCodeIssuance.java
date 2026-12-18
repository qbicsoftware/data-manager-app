package life.qbic.identity.application.mfa;

import static java.util.Objects.requireNonNull;
import static life.qbic.logging.service.LoggerFactory.logger;

import java.time.Instant;
import java.util.List;
import life.qbic.identity.domain.model.mfa.MfaAuditEvent;
import life.qbic.identity.domain.model.mfa.RecoveryCode;
import life.qbic.identity.domain.model.mfa.RecoveryCodeEncoder;
import life.qbic.identity.domain.model.mfa.RecoveryCodes;
import life.qbic.identity.domain.repository.RecoveryCodeRepository;
import life.qbic.logging.api.Logger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * <b>One attempt at issuing a recovery-code set — exactly one transaction</b>
 *
 * <p>Split out of {@link RecoveryCodeService} so that a deadlock can be retried without the retry
 * running inside the transaction that just rolled back. A {@link
 * org.springframework.dao.PessimisticLockingFailureException} marks the surrounding transaction
 * rollback-only; re-running the statement inside it cannot work, so the caller in {@link
 * RecoveryCodeService} retries <em>this</em> method, which opens a new transaction each time.</p>
 *
 * <h3>Why READ COMMITTED</h3>
 * <p>Retire-then-insert is a range {@code UPDATE} over the non-unique {@code userId} index followed
 * by ten {@code INSERT}s into the same index. At MariaDB's default REPEATABLE READ both statements
 * take next-key (gap) locks on that index, so two transactions issuing codes at the same time — for
 * two different accounts, on two different application instances, therefore with no shared
 * in-process lock — fight over the same gaps and one is aborted with "Deadlock found when trying to
 * get lock" on the insert. Measured in production: three of four parallel enrolments failed inside
 * the same second.</p>
 *
 * <p>READ COMMITTED removes the gap locks, which is what makes the cross-account case safe. The
 * per-account {@code users} row lock taken below covers the same-account case, where the lock order
 * (retire, then insert) matters. Neither replaces the other: the account lock cannot serialise two
 * different accounts, and the isolation level alone cannot stop two transactions for one account
 * from retiring each other's rows.</p>
 *
 * <p><b>Redemption is untouched.</b> It reads one row by its globally unique hash under
 * {@code PESSIMISTIC_WRITE} in {@link RecoveryCodeRepository#consumeIfUsable}, which is a current
 * read at every isolation level.</p>
 *
 * @since 1.0.0
 */
@Service
public class RecoveryCodeIssuance {

  private static final Logger log = logger(RecoveryCodeIssuance.class);

  private final RecoveryCodeRepository recoveryCodeRepository;
  private final RecoveryCodeEncoder recoveryCodeEncoder;
  private final MfaAuditTrail auditTrail;

  public RecoveryCodeIssuance(RecoveryCodeRepository recoveryCodeRepository,
      RecoveryCodeEncoder recoveryCodeEncoder, MfaAuditTrail auditTrail) {
    this.recoveryCodeRepository = requireNonNull(recoveryCodeRepository,
        "recoveryCodeRepository must not be null");
    this.recoveryCodeEncoder = requireNonNull(recoveryCodeEncoder,
        "recoveryCodeEncoder must not be null");
    this.auditTrail = requireNonNull(auditTrail, "auditTrail must not be null");
  }

  /**
   * Retires every unused code of the account and stores a fresh set, in one transaction.
   *
   * @param userId the account
   * @param now    the generation instant
   * @return the plaintext codes, to be shown exactly once
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public RecoveryCodeSet issue(String userId, Instant now) {
    requireNonNull(userId, "userId must not be null");
    requireNonNull(now, "now must not be null");

    // Serialise per account BEFORE touching the recovery-code table: the retire-then-insert order is
    // what makes two concurrent regenerations for one account leave exactly one live set.
    recoveryCodeRepository.lockAccount(userId);

    List<String> rawCodes = RecoveryCodes.generate();
    int retired = recoveryCodeRepository.invalidateAllFor(userId, now);
    recoveryCodeRepository.saveAll(rawCodes.stream()
        .map(code -> RecoveryCode.issue(userId, recoveryCodeEncoder.hash(code), now))
        .toList());

    // Counts only: the codes themselves must never reach a log appender.
    auditTrail.succeeded(userId, MfaAuditEvent.Event.RECOVERY_CODES_GENERATED, null, null, now);
    log.info("Generated %d recovery codes for user %s (%d previous codes retired)"
        .formatted(rawCodes.size(), userId, retired));
    return new RecoveryCodeSet(userId, rawCodes, now);
  }
}
