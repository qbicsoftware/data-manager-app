package life.qbic.identity.application.mfa

import life.qbic.identity.domain.model.mfa.MfaPolicyMode
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Duration
import java.time.Instant

/**
 * <b>The posture switch (ADR 0011 P1).</b>
 *
 * <p>Two properties matter: the default must not silently change behaviour for an installation that
 * has not decided anything, and a typo must fail at startup instead of being read as "off" by someone
 * who believes enforcement is on.</p>
 */
class MfaPolicySpec extends Specification {

    def "the default posture is OFF, so deploying the challenge changes nothing"() {
        when:
        def policy = new MfaPolicy("OFF", MfaPolicy.DEFAULT_GRACE, "")

        then:
        policy.mode() == MfaPolicyMode.OFF
        policy.grace() == Duration.ofHours(48)
    }

    @Unroll
    def "the mode is read case-insensitively and tolerantly: '#value'"() {
        expect: "a past cut-off, because REQUIRED now refuses to start without one"
        new MfaPolicy(value, Duration.ofHours(1), "2020-01-01T00:00:00Z").mode() == expected

        where:
        value           | expected
        "optional"      | MfaPolicyMode.OPTIONAL
        " REQUIRED "    | MfaPolicyMode.REQUIRED
        "Off"           | MfaPolicyMode.OFF
    }

    @Unroll
    def "an unknown mode fails loudly rather than defaulting to off: '#value'"(String value) {
        when:
        new MfaPolicy(value, Duration.ofHours(1), "")

        then: "a typo must not disable a security control silently"
        def e = thrown(IllegalArgumentException)
        e.message.contains("allowed values")

        where:
        value << ["enabled", "", "REQUIRE", "2"]
    }

    def "a missing mode is refused"() {
        when:
        new MfaPolicy(null, Duration.ofHours(1), "")

        then:
        thrown(NullPointerException)
    }

    @Unroll
    def "a non-positive grace window is refused (#window)"(Duration window) {
        when: "a zero window is a lockout with extra steps"
        new MfaPolicy("REQUIRED", window, "2026-11-20T00:00:00Z")

        then:
        thrown(IllegalArgumentException)

        where:
        window << [Duration.ZERO, Duration.ofMinutes(-1)]
    }

    def "a missing grace window is refused"() {
        when:
        new MfaPolicy("REQUIRED", null, "2026-11-20T00:00:00Z")

        then:
        thrown(NullPointerException)
    }

    // --------------------------------------------------- REQUIRED must name when it came into force

    @Unroll
    def "REQUIRED without a cut-off refuses to start: '#cutoff'"(String cutoff) {
        when: "without it, an account registered a minute ago is handed a 48-hour window"
        new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, cutoff)

        then: "the deployment is stopped, not silently made permissive"
        def e = thrown(IllegalArgumentException)
        e.message.contains("grace-cutoff")
        e.message.contains("REQUIRED")

        where:
        cutoff << [null, "", "   "]
    }

    @Unroll
    def "#mode needs no cut-off, because no window is ever granted"(String mode) {
        expect: "only REQUIRED turns an unconfigured cut-off into a hole"
        new MfaPolicy(mode, MfaPolicy.DEFAULT_GRACE, "").mode().name() == mode

        where:
        mode << ["OFF", "OPTIONAL"]
    }

    def "the refusal names the deadline-shaped remedy, not just the missing key"() {
        when:
        new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, "")

        then: "the operator needs to know what to put there, and why it matters"
        def e = thrown(IllegalArgumentException)
        e.message.contains("ISO-8601")
        e.message.toLowerCase().contains("regist")
    }

    // ---------------------------------------------------------------- who is owed a grace window

    @Unroll
    def "without a cut-off (only possible outside REQUIRED) every account is owed a window: #mode"(
            String mode) {
        given:
        def policy = new MfaPolicy(mode, MfaPolicy.DEFAULT_GRACE, "")

        expect: "a deployment that has not been flipped keeps the forgiving answer"
        policy.graceCutoff().isEmpty()
        policy.graceEligible(Instant.now())
        policy.graceEligible(null)

        where:
        mode << ["OFF", "OPTIONAL"]
    }

    def "a registration date exactly at the cut-off is not owed a window"() {
        given: "the posture was in force at that instant, so nothing changed under this account"
        def cutOff = Instant.parse("2026-11-20T00:00:00Z")
        def policy = new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, cutOff.toString())

        expect:
        !policy.graceEligible(cutOff)
        policy.graceEligible(cutOff.minusNanos(1))
    }

    def "an account created before the cut-off is owed a window, one created after is not"() {
        given:
        def cutOff = Instant.parse("2026-11-20T00:00:00Z")
        def policy = new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, cutOff.toString())

        expect:
        policy.graceCutoff().get() == cutOff
        policy.graceEligible(cutOff.minusSeconds(1))
        !policy.graceEligible(cutOff.plusSeconds(1))
        !policy.graceEligible(cutOff)
    }

    def "an unknown registration date is treated as eligible, never as new"() {
        given:
        def policy = new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, "2026-11-20T00:00:00Z")

        expect: "a data gap must not turn into a mandatory-enrolment decision"
        policy.graceEligible(null)
    }

    def "a cut-off that is not an ISO instant fails at startup"() {
        when: "reading it as 'unset' would silently keep granting windows"
        new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, "20.11.2026")

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains("ISO-8601")
        e.message.contains("qbic.security.mfa.grace-cutoff")
    }

    def "a cut-off with surrounding whitespace is accepted"() {
        expect: "copy-pasted configuration should not fail, and should not change the meaning"
        new MfaPolicy("REQUIRED", MfaPolicy.DEFAULT_GRACE, " 2026-11-20T00:00:00Z ")
                .graceCutoff().get() == Instant.parse("2026-11-20T00:00:00Z")
    }
}
