package life.qbic.identity.application.mfa

import life.qbic.identity.application.throttle.AuthAttemptThrottle
import life.qbic.identity.domain.model.mfa.RecoveryCode
import life.qbic.identity.domain.model.mfa.RecoveryCodeEncoder
import life.qbic.identity.domain.model.mfa.RecoveryCodes
import life.qbic.identity.domain.repository.AuthAttemptCounter
import life.qbic.identity.domain.repository.RecoveryCodeRepository
import org.springframework.dao.CannotAcquireLockException
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import spock.lang.Specification

import java.time.Duration
import java.time.Instant

/**
 * <b>Generate once, redeem once, regenerate retires the old set (AUTH-R-03).</b>
 *
 * <p>The plaintext codes exist exactly once, on the screen after generation. Everything else — the
 * store, the return value after redemption, the log — sees hashes or counts.</p>
 */
class RecoveryCodeServiceSpec extends Specification {

    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z")
    private static final String USER = "u-1"

    FakeRepository repository
    RecoveryCodeEncoder encoder
    MfaAuditTrail audit
    AuthAttemptThrottle throttle
    RecoveryCodeIssuance issuance
    RecoveryCodeService service

    def setup() {
        repository = new FakeRepository()
        encoder = new RecoveryCodeEncoder("p".repeat(RecoveryCodeEncoder.MIN_PEPPER_LENGTH))
        audit = new MfaAuditTrail(new RecordingAuditRepository())
        issuance = new RecoveryCodeIssuance(repository, encoder, audit)
        // Generous allowance: these cases are about generation and redemption semantics, and the
        // throttle has its own spec (RecoveryCodeThrottleSpec).
        throttle = new AuthAttemptThrottle(
                new PermissiveCounter(), 10, Duration.ofMinutes(15), Duration.ofMinutes(15),
                5, Duration.ofMinutes(15), Duration.ofMinutes(15),
                1000, Duration.ofMinutes(15), Duration.ofMinutes(15))
        service = new RecoveryCodeService(repository, encoder, throttle, audit, issuance)
    }

    // ---------------------------------------------------------------- deadlock handling

    def "a deadlock while issuing is retried in a new transaction and then succeeds"() {
        given: "the first attempt is the victim InnoDB picked"
        def flaky = new LockLosingIssuance(repository, encoder, audit)
        def retrying = new RecoveryCodeService(repository, encoder, throttle, audit, flaky)

        when:
        def set = retrying.generate(USER, NOW)

        then: "the retry runs the whole unit of work again, not the single statement"
        flaky.attempts == 2
        set.codes().size() == RecoveryCodes.SET_SIZE
    }

    def "a deadlock that outlives every attempt is reported, not swallowed"() {
        given:
        def alwaysLocked = new LockLosingIssuance(repository, encoder, audit)
        alwaysLocked.failures = Integer.MAX_VALUE
        def retrying = new RecoveryCodeService(repository, encoder, throttle, audit, alwaysLocked)

        when:
        retrying.generate(USER, NOW)

        then: "the caller can tell the user; the view catch is what turns this into a sentence"
        thrown(CannotAcquireLockException)
        alwaysLocked.attempts == RecoveryCodeService.MAX_GENERATION_ATTEMPTS
    }

    def "a failure that is not a lock collision is not retried"() {
        given:
        def broken = new FailingIssuance(repository, encoder, audit)
        def notRetrying = new RecoveryCodeService(repository, encoder, throttle, audit, broken)

        when:
        notRetrying.generate(USER, NOW)

        then:
        def failure = thrown(IllegalStateException)
        failure.message == "boom"
        broken.attempts == 1
    }

    def "an interrupted retry stops instead of spinning against the lock"() {
        given:
        def locked = new LockLosingIssuance(repository, encoder, audit)
        locked.failures = Integer.MAX_VALUE
        def retrying = new RecoveryCodeService(repository, encoder, throttle, audit, locked)

        when: "the thread is already interrupted when the first attempt loses the lock"
        Thread.currentThread().interrupt()
        Throwable failure = null
        try {
            retrying.generate(USER, NOW)
        } catch (CannotAcquireLockException e) {
            failure = e
        } finally {
            Thread.interrupted()
        }

        then: "one attempt, no sleeping, no second try"
        failure != null
        locked.attempts == 1
    }

    def "the issuing transaction runs at READ COMMITTED"() {
        expect: "gap locks on the userId index are what two different accounts collide on, so the isolation level is part of the fix, not a detail"
        def issue = RecoveryCodeIssuance.getMethod("issue", String, Instant)
        def annotation = issue.getAnnotation(Transactional)
        annotation != null
        annotation.isolation() == Isolation.READ_COMMITTED
    }

    // ---------------------------------------------------------------- generation

    def "generating returns ten codes and persists only their hashes"() {
        when:
        def set = service.generate(USER, NOW)

        then:
        set.userId() == USER
        set.codes().size() == RecoveryCodes.SET_SIZE
        set.formattedCodes().every { it ==~ /[A-Z2-7]{4}-[A-Z2-7]{4}-[A-Z2-7]{4}/ }

        and: "the database holds hashes, never the codes themselves"
        repository.codes.size() == RecoveryCodes.SET_SIZE
        set.codes().every { code ->
            repository.codes.every { stored ->
                stored.codeHash() != code && !stored.codeHash().toUpperCase().contains(code)
            }
        }
        repository.codes.every { it.codeHash() ==~ /[0-9a-f]{64}/ }
        repository.codes.every { it.userId() == USER }
    }

    def "the generated set is usable: every returned code redeems exactly once"() {
        given:
        def set = service.generate(USER, NOW)

        expect:
        set.codes().every { service.redeem(it, NOW.plusSeconds(60)) }

        and: "and none of them works again"
        set.codes().every { !service.redeem(it, NOW.plusSeconds(120)) }
    }

    def "regenerating retires every unused code of the previous set"() {
        given:
        def first = service.generate(USER, NOW)
        service.redeem(first.codes()[0], NOW.plusSeconds(10))

        when:
        def second = service.generate(USER, NOW.plus(Duration.ofDays(1)))

        then: "exactly one live set: the user cannot keep two by generating again"
        repository.usable(USER) == RecoveryCodes.SET_SIZE
        !service.redeem(first.codes()[1], NOW.plus(Duration.ofDays(1)).plusSeconds(5))
        second.codes().every { service.redeem(it, NOW.plus(Duration.ofDays(1)).plusSeconds(5)) }

        and: "the code that was already spent keeps 'used', not 'retired'"
        repository.codes.find { it.codeHash() == encoder.hash(first.codes()[0]) }.usedAt() != null
        repository.codes.find { it.codeHash() == encoder.hash(first.codes()[1]) }.usedAt() == null
    }

    def "generation locks the account before it retires and inserts codes"() {
        when:
        service.generate(USER, NOW)

        then: "the account row lock serialises regeneration per account, ahead of the table writes"
        repository.events.first() == "lock:$USER"
        repository.events.indexOf("lock:$USER") < repository.events.indexOf("invalidate:$USER")
        repository.events.indexOf("invalidate:$USER") < repository.events.indexOf("save")
    }

    // ---------------------------------------------------------------- redemption

    def "an unknown code is refused without saying why"() {
        given:
        service.generate(USER, NOW)

        expect: "unknown, already used and retired must all look the same (AUTH-NFR-03)"
        !service.redeem("A2B3C4D5E6F7", NOW)
    }

    def "a malformed code is a failed attempt, not an exception on the login path"() {
        expect:
        !service.redeem("nonsense", NOW)
        !service.redeem("A2B3C4D5E6F", NOW)
        !service.redeem("A2B3C4D5E6F0", NOW)
    }

    def "a code typed with hyphens and lower case still redeems"() {
        given:
        def set = service.generate(USER, NOW)

        expect: "the user copied what was printed, not what was stored"
        service.redeem(set.formattedCodes()[0].toLowerCase(), NOW.plusSeconds(30))
    }

    def "remaining counts what is still usable"() {
        given:
        def set = service.generate(USER, NOW)

        expect:
        service.remaining(USER) == RecoveryCodes.SET_SIZE

        when:
        service.redeem(set.codes()[0], NOW.plusSeconds(10))

        then:
        service.remaining(USER) == RecoveryCodes.SET_SIZE - 1
    }

    // ---------------------------------------------------------------- login challenge (M4-3)

    def "a code of the mid-login account redeems and is spent"() {
        given:
        def set = service.generate(USER, NOW)

        expect:
        service.redeemFor(USER, set.codes()[0], NOW.plusSeconds(30)).redeemed()
        service.remaining(USER) == RecoveryCodes.SET_SIZE - 1

        and: "and only once"
        !service.redeemFor(USER, set.codes()[0], NOW.plusSeconds(60)).redeemed()
    }

    def "another account's code is refused AND not spent — the owner may still need it"() {
        given: "codes generated for u-2"
        def other = service.generate("u-2", NOW)

        when: "u-1 is mid-login and presents one of them"
        def accepted = service.redeemFor("u-1", other.codes()[0], NOW.plusSeconds(30)).redeemed()

        then: "refused, and u-2 still has a working set"
        !accepted
        service.remaining("u-2") == RecoveryCodes.SET_SIZE

        and: "the legitimate owner can still use it"
        service.redeemFor("u-2", other.codes()[0], NOW.plusSeconds(60))
    }

    def "a malformed recovery code at the challenge is a failed attempt, not an exception"() {
        expect:
        !service.redeemFor(USER, "nonsense", NOW).redeemed()
        !service.redeemFor(USER, "", NOW).redeemed()
    }

    def "the challenge path requires an account"() {
        when:
        service.redeemFor(null, "A2B3C4D5E6F7", NOW)

        then:
        thrown(NullPointerException)
    }

    // ---------------------------------------------------------------- wiring

    def "every method that consumes a code is transactional"() {
        // The repository takes a PESSIMISTIC_WRITE lock and flushes; without an active transaction
        // Hibernate throws "No active transaction" — at runtime, on the login path, which is how this
        // was found. The fake repository in these specs cannot reproduce it, so assert the annotation.
        expect:
        ["redeem", "redeemFor"].every { name ->
            def method = RecoveryCodeService.getMethods().find { it.name == name }
            method != null && method.isAnnotationPresent(Transactional)
        }
    }

    def "generation is transactional too — in the issuer, so the retry can reopen it"() {
        expect: "generate itself must not be @Transactional: a retried attempt needs a new transaction, and an inner call would join the rolled-back one"
        def generate = RecoveryCodeService.getMethods().find { it.name == "generate" }
        generate != null
        !generate.isAnnotationPresent(Transactional)

        and:
        RecoveryCodeIssuance.getMethod("issue", String, Instant)
                .isAnnotationPresent(Transactional)
    }

    // ---------------------------------------------------------------- plaintext hygiene

    def "the returned set does not print its codes"() {
        when:
        def set = service.generate(USER, NOW)

        then: "this object is short-lived by design; a log line or session dump is its likely fate"
        set.toString().contains(USER)
        set.codes().every { !set.toString().contains(it) }
    }

    def "generation requires an account and an instant"() {
        when:
        service.generate(" ", NOW)

        then:
        thrown(IllegalArgumentException)

        when:
        service.generate(USER, null)

        then:
        thrown(NullPointerException)
    }

    // ---------------------------------------------------------------- fake

    /** In-memory store with the same semantics the JPA adapter gives: hashes are unique, use is final. */
    /** Never blocks: the cases here are about semantics, not about the rate limit. */
    static class PermissiveCounter implements AuthAttemptCounter {
        @Override
        Counter increment(String scope, String key, Instant now, Duration window) {
            return new Counter(1, null)
        }

        @Override
        void block(String scope, String key, Instant blockedUntil) {
        }

        @Override
        Counter peek(String scope, String key) {
            return new Counter(0, null)
        }

        @Override
        void clear(String scope, String key) {
        }
    }

    /** Fails the first {@code failures} attempts the way InnoDB does: a lock-acquisition error. */
    static class LockLosingIssuance extends RecoveryCodeIssuance {

        int attempts = 0
        int failures = 1

        LockLosingIssuance(RecoveryCodeRepository repository, RecoveryCodeEncoder encoder,
                           MfaAuditTrail audit) {
            super(repository, encoder, audit)
        }

        @Override
        RecoveryCodeSet issue(String userId, Instant now) {
            attempts++
            if (attempts <= failures) {
                throw new CannotAcquireLockException("Deadlock found when trying to get lock")
            }
            super.issue(userId, now)
        }
    }

    /** A failure that no retry can fix. */
    static class FailingIssuance extends RecoveryCodeIssuance {

        int attempts = 0

        FailingIssuance(RecoveryCodeRepository repository, RecoveryCodeEncoder encoder,
                        MfaAuditTrail audit) {
            super(repository, encoder, audit)
        }

        @Override
        RecoveryCodeSet issue(String userId, Instant now) {
            attempts++
            throw new IllegalStateException("boom")
        }
    }

    static class FakeRepository implements RecoveryCodeRepository {

        final List<RecoveryCode> codes = []
        final List<String> events = []

        @Override
        void lockAccount(String userId) {
            events << "lock:$userId"
        }

        @Override
        List<RecoveryCode> saveAll(List<RecoveryCode> toStore) {
            events << "save"
            // RecoveryCode.issue() has no id; emulate the surrogate key for the fake.
            toStore.each { codes << it }
            return toStore
        }

        @Override
        List<RecoveryCode> findAllByUserId(String userId) {
            codes.findAll { it.userId() == userId }
        }

        @Override
        long countUsableByUserId(String userId) {
            usable(userId)
        }

        @Override
        int invalidateAllFor(String userId, Instant now) {
            events << "invalidate:$userId"
            int retired = 0
            codes.findAll { it.userId() == userId && it.isUsable() }.each {
                if (it.invalidate(now)) retired++
            }
            retired
        }

        @Override
        Optional<RecoveryCode> consumeIfUsable(String codeHash, Instant now) {
            return consumeFor(codeHash, null, now)
        }

        @Override
        Optional<RecoveryCode> consumeIfUsableForUser(String codeHash, String userId, Instant now) {
            return consumeFor(codeHash, userId, now)
        }

        private Optional<RecoveryCode> consumeFor(String codeHash, String userId, Instant now) {
            def match = codes.find {
                it.codeHash() == codeHash && it.isUsable()
                        && (userId == null || it.userId() == userId)
            }
            if (match == null) {
                return Optional.empty()
            }
            match.consume(now)
            return Optional.of(match)
        }

        long usable(String userId) {
            codes.count { it.userId() == userId && it.isUsable() }
        }
    }
}
