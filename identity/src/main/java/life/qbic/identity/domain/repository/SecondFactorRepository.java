package life.qbic.identity.domain.repository;

import java.util.List;
import java.util.Optional;
import life.qbic.identity.domain.model.mfa.SecondFactor;

/**
 * <b>Second factor repository</b>
 *
 * <p>Persistence port for {@link SecondFactor}. Implemented in {@code identity-infrastructure}.</p>
 *
 * <p>The read methods are split by intent rather than by convenience, because the two callers need
 * different things and mixing them is how a disabled factor ends up being counted as enrolment:</p>
 * <ul>
 *   <li>the login path asks {@link #hasActiveFactor} — disabled factors must not count, and the
 *       answer has to be cheap;</li>
 *   <li>the settings surface asks {@link #findAllByUserId} — a user must be able to see the factor
 *       they removed, otherwise "I removed it and it still shows up" and "I removed it and it is
 *       gone" look identical.</li>
 * </ul>
 *
 * @since 1.0.0
 */
public interface SecondFactorRepository {

  /**
   * @return the persisted, managed instance. Callers must use the returned value rather than the
   *     argument: {@code merge} leaves the argument detached, so mutating it afterwards would not be
   *     flushed.
   */
  SecondFactor save(SecondFactor factor);

  Optional<SecondFactor> findById(long id);

  /**
   * @param userId the account
   * @return every factor of the account, newest first, <b>including disabled ones</b>
   */
  List<SecondFactor> findAllByUserId(String userId);

  /**
   * @param userId the account
   * @return the factors that may be presented, newest first
   */
  List<SecondFactor> findActiveByUserId(String userId);

  /**
   * The question the login path asks (AUTH-R-02: enrolment means an <em>active</em> factor).
   *
   * @param userId the account
   * @return {@code true} if the account has at least one factor that is not disabled
   */
  boolean hasActiveFactor(String userId);

  /**
   * Serialises enrolment for one account by locking the account's {@code users} row.
   *
   * <p>Confirmation is check-then-insert: does this account already have the factor this pending
   * enrolment produced? Two sessions confirming the same enrolment at the same moment both answer
   * "no" and both insert, which is how one account ended up with factor ids 1 and 2 created in the
   * same millisecond in production. The lock makes the pair sequential so the second confirmation
   * sees the first one's row.</p>
   *
   * <p><b>Default throws, deliberately.</b> A no-op default would let a future adapter drop the lock
   * silently; throwing makes that a test failure instead. Fakes that never confirm a duplicated
   * enrolment need no implementation, and any fake that does will say so loudly.</p>
   *
   * <p>Must be called inside the transaction that performs the insert.</p>
   *
   * @param userId the account to lock
   */
  default void lockAccount(String userId) {
    throw new UnsupportedOperationException(
        "lockAccount must be implemented by the persistence adapter of " + getClass().getName());
  }
}
