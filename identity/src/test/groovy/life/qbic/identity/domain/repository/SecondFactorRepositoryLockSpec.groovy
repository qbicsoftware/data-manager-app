package life.qbic.identity.domain.repository

import life.qbic.identity.domain.model.mfa.SecondFactor
import spock.lang.Specification

/**
 * <b>The enrolment lock is not optional (AUTH-R-02)</b>
 *
 * <p>{@code lockAccount} is the only thing that stops two concurrent confirmations from creating two
 * factors for one account, and the default implementation deliberately throws rather than doing
 * nothing: a no-op default would let a future adapter drop the lock without any test noticing.</p>
 *
 * <p>This spec pins that decision. An adapter that implements the port must override the method, and a
 * fake that never confirms a duplicated enrolment does not have to — but if a fake does reach it, the
 * failure is loud and immediate instead of a silently unlocked enrolment.</p>
 */
class SecondFactorRepositoryLockSpec extends Specification {

  def "an adapter that does not implement the lock fails loudly rather than silently unlocking"() {
    given: 'an implementation that overrides everything except lockAccount'
    SecondFactorRepository withoutLock = new SecondFactorRepository() {
      @Override
      SecondFactor save(SecondFactor factor) { factor }

      @Override
      Optional<SecondFactor> findById(long id) { Optional.empty() }

      @Override
      List<SecondFactor> findAllByUserId(String userId) { [] }

      @Override
      List<SecondFactor> findActiveByUserId(String userId) { [] }

      @Override
      boolean hasActiveFactor(String userId) { false }
    }

    when:
    withoutLock.lockAccount('u-1')

    then: 'the message names the adapter, because that is the class someone has to open'
    def failure = thrown(UnsupportedOperationException)
    failure.message.contains('lockAccount')
  }
}
