package life.qbic.identity.application.mfa

import life.qbic.identity.domain.model.EmailAddress
import life.qbic.identity.domain.model.EncryptedPassword
import life.qbic.identity.domain.model.FullName
import life.qbic.identity.domain.model.User
import life.qbic.identity.domain.model.UserId
import life.qbic.identity.domain.repository.UserDataStorage
import life.qbic.identity.domain.repository.UserRepository
import org.springframework.data.domain.Pageable
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Duration
import java.time.Instant

/**
 * <b>Who is owed a grace window — the seam that was never covered.</b>
 *
 * <p>{@link GraceEligibility} is the last input {@code MfaGate} needs and the only one that comes from
 * the database, which made it the one place the "a new registrant is handed 48 hours" hole could hide:
 * the gate's own specs were green, and the adapter that feeds it had no spec at all. These assertions
 * pin the translation from <em>account record + configured cut-off</em> into <em>one boolean</em>.</p>
 *
 * <p>The failure direction is the important part. A wrong "eligible" grants a window that should not
 * exist; a wrong "not eligible" sends a real, existing user into mandatory enrolment during a partial
 * outage of the account table. The second is worse, so every unreadable answer is "eligible".</p>
 */
class UserGraceEligibilitySpec extends Specification {

    private static final Instant CUTOFF = Instant.parse("2026-11-20T00:00:00Z")
    private static final String EXISTING = "8c2b5d19-4e77-4f02-b3aa-9d61c0e2f4a7"
    private static final String REGISTRANT = "3f1a7c2e-0b6d-4a51-9c8e-2d7f4b6a1c33"
    private static final Duration GRACE = Duration.ofHours(48)

    /**
     * A written-out fake, not a Spock mock of the port and not {@code UserRepository.getInstance(...)}.
     *
     * <p>Both alternatives were tried and both lie here. The static singleton keeps the first storage
     * it was ever handed, so a later stub applies to an object nothing is using. A map coerced to the
     * interface accepts Spock's {@code >>} interaction syntax without error and without effect, so the
     * spec passes while the production code path is never exercised — which it did, for two cases,
     * before this fake replaced it.</p>
     */
    FakeUserStorage storage = new FakeUserStorage()
    UserGraceEligibility eligibility

    private static User account() {
        return User.create(FullName.from("Ada Lovelace"), EmailAddress.from("ada@example.org"),
                "ada", EncryptedPassword.from("a-very-Secur3-pass".toCharArray()))
    }

    private UserGraceEligibility forPolicy(String mode, String cutoff) {
        return new UserGraceEligibility(new TestUserRepository(storage),
                new MfaPolicy(mode, GRACE, cutoff))
    }

    def "an account registered before the cut-off is owed a window"() {
        given: "the account is older than the flip, so it was already in use when the posture changed"
        eligibility = forPolicy("REQUIRED", Instant.now().plus(Duration.ofDays(1)).toString())
        storage.users << account()

        expect:
        eligibility.isEligible(EXISTING)

        and: "the account that was asked about is the one the login path named"
        storage.lastQueried == UserId.from(EXISTING)
    }

    def "an account registered while REQUIRED is already in force is not owed one"() {
        given: "the posture was switched on yesterday; this account is created now"
        eligibility = forPolicy("REQUIRED", Instant.now().minus(Duration.ofDays(1)).toString())
        storage.users << account()

        expect: "nothing changed under it, so it enrols at its first login instead"
        !eligibility.isEligible(REGISTRANT)
    }

    // ------------------------------------------------------- the conservative direction

    def "an account that cannot be found is treated as eligible"() {
        given: "a lookup that answers empty is a data gap, not evidence of a new account"
        eligibility = forPolicy("REQUIRED", CUTOFF.toString())
        storage.users.clear()

        expect:
        eligibility.isEligible(EXISTING)
    }

    def "a failing account lookup is treated as eligible, not as a new account"() {
        given: "a partial outage of the account table must not push users into mandatory enrolment"
        eligibility = forPolicy("REQUIRED", CUTOFF.toString())
        storage.failure = new IllegalStateException("connection reset")

        expect:
        eligibility.isEligible(EXISTING)
    }

    def "an id that is not a UUID is treated as eligible and does not propagate"() {
        given:
        eligibility = forPolicy("REQUIRED", CUTOFF.toString())

        expect: "UserId.from throws on a malformed id; the login path must never see that"
        eligibility.isEligible("not-a-uuid")
    }

    // ------------------------------------------------------- when there is no cut-off at all

    @Unroll
    def "without a cut-off every account is eligible and the database is never read: #mode"(
            String mode) {
        given:
        eligibility = forPolicy(mode, "")

        when:
        boolean eligible = eligibility.isEligible(EXISTING)

        then: "answering without a query is what keeps every non-REQUIRED deployment unaffected"
        eligible
        storage.lookups == 0

        where:
        mode << ["OFF", "OPTIONAL"]
    }

    def "a null id is a programming error and is refused loudly"() {
        given:
        eligibility = forPolicy("REQUIRED", CUTOFF.toString())

        when:
        eligibility.isEligible(null)

        then:
        thrown(NullPointerException)
    }
}

/**
 * Reaches {@code UserRepository}'s protected constructor, so the spec gets a repository bound to its
 * own storage instead of whatever the process-wide singleton was initialised with.
 */
class TestUserRepository extends UserRepository {

    TestUserRepository(UserDataStorage dataStorage) {
        super(dataStorage)
    }
}

/**
 * Behaves like the user table for the one query this adapter makes, and counts how often it was asked
 * so "no database read" can be asserted without a mocking framework.
 */
class FakeUserStorage implements UserDataStorage {

    final List<User> users = []
    RuntimeException failure
    int lookups = 0
    UserId lastQueried

    /**
     * Answers with the one account in {@code users}, and records the id it was asked for. Not matched
     * on id: {@code User.create} mints a random one, so an id comparison here would answer "empty" and
     * silently exercise the wrong branch — the unknown-date rule, which says "eligible". The id that
     * was passed is asserted separately.
     */
    @Override
    Optional<User> findUserById(UserId id) {
        lookups++
        lastQueried = id
        if (failure != null) {
            throw failure
        }
        return users.isEmpty() ? Optional.empty() : Optional.of(users.first())
    }

    @Override
    List<User> findUsersByEmailAddress(EmailAddress emailAddress) {
        return users.findAll { it.emailAddress() == emailAddress }
    }

    @Override
    void save(User user) {
        users << user
    }

    @Override
    List<User> findAllActiveUsers() {
        return users.findAll { it.isActive() }
    }

    @Override
    Optional<User> findUserByUserName(String userName) {
        return users.find { it.userName() == userName }
    }

    @Override
    List<User> queryActiveUsersWithFilter(String filter, Pageable pageable) {
        return users
    }

    @Override
    Optional<User> findByOidcIdEqualsAndOidcIssuerEquals(String oidcId, String oidcIssuer) {
        return Optional.empty()
    }
}
