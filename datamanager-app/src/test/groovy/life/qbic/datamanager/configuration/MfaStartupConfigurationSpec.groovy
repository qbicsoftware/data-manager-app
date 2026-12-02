package life.qbic.datamanager.configuration

import life.qbic.identity.application.mfa.MfaPolicy
import life.qbic.identity.domain.model.mfa.MfaPolicyMode
import spock.lang.Specification
import spock.lang.Unroll

import java.time.Duration
import java.time.Instant

/**
 * <b>The shipped configuration must actually start, and must actually force enrolment.</b>
 *
 * <p>The gate, the policy and the eligibility adapter are each covered on their own. What none of
 * those specs can see is the value the application is deployed with: a correct rule reading a
 * property that is absent is indistinguishable from no rule at all. This spec binds
 * {@code application.properties} exactly as Spring does and asks the resulting policy the two
 * questions that decide whether a brand-new account can skip enrolment.</p>
 *
 * <p>It is here rather than in {@code MfaPolicySpec} because it is about <em>this deployment's
 * configuration file</em>, not about the policy's behaviour.</p>
 */
class MfaStartupConfigurationSpec extends Specification {

    private static Properties applicationProperties() {
        def candidates = [new File('src/main/resources/application.properties'),
                          new File('datamanager-app/src/main/resources/application.properties')]
        def file = candidates.find { it.exists() }
        assert file != null : "application.properties not found from ${new File('.').absolutePath}"
        def properties = new Properties()
        file.withInputStream { properties.load(it) }
        return properties
    }

    /**
     * The policy as the running application would construct it: the file's values, with the same
     * fallbacks the {@code @Value} annotations declare ({@code :OFF}, {@code :PT48H}, empty).
     *
     * <p>Read directly rather than through Spring's {@code Binder}, which in Groovy resolves to the
     * wrong constructor overload. The contract under test is "these three strings, read from this
     * file", not "Spring can bind a map".</p>
     */
    private static MfaPolicy policyFromShippedConfiguration() {
        def properties = applicationProperties()
        return new MfaPolicy(
                properties.getProperty('qbic.security.mfa.mode', 'OFF'),
                Duration.parse(properties.getProperty('qbic.security.mfa.grace', 'PT48H')),
                properties.getProperty('qbic.security.mfa.grace-cutoff', ''))
    }

    def "the shipped configuration starts"() {
        when: "REQUIRED without a cut-off is now a startup failure, so this is a real gate"
        def policy = policyFromShippedConfiguration()

        then: "the deployment boots, which is not true of every edit to these two keys"
        policy != null
    }

    def "the shipped configuration is enforcing, not just claiming to"() {
        when:
        def policy = policyFromShippedConfiguration()

        then:
        policy.mode() == MfaPolicyMode.REQUIRED

        and: "a cut-off is present, which REQUIRED now requires"
        policy.graceCutoff().isPresent()
    }

    def "an account registering today is not handed a grace window"() {
        given: "this is the behaviour the change is about — the whole reason the cut-off is mandatory"
        def policy = policyFromShippedConfiguration()

        expect: "a registrant arrives while REQUIRED is already in force, so it enrols or it does not get in"
        !policy.graceEligible(Instant.now())

        and: "it is not a lockout of the existing population: anything registered before the flip is owed a window"
        policy.graceEligible(policy.graceCutoff().get().minusSeconds(1))
    }

    def "the shipped cut-off is in the past, so it does not describe a future flip"() {
        when: "a cut-off in the future would mean no account is owed a window for a while yet"
        def policy = policyFromShippedConfiguration()

        then:
        policy.graceCutoff().get().isBefore(Instant.now())
    }

    @Unroll
    def "REQUIRED without a cut-off is refused by the same constructor Spring uses: '#cutoff'"(String cutoff) {
        when: "the failure must happen at startup, not at the first login of a new registrant"
        new MfaPolicy('REQUIRED', Duration.ofHours(48), cutoff)

        then:
        def e = thrown(IllegalArgumentException)
        e.message.contains('grace-cutoff')

        where:
        cutoff << ['', '   ']
    }
}
