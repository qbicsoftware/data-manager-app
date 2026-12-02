package life.qbic.datamanager.configuration

import spock.lang.Specification
import spock.lang.Unroll

/**
 * <b>The distribution template must stay a working blueprint.</b>
 *
 * <p>{@code application.properties.template} is the single source of truth for a deployment
 * configuration — administrators set values there directly rather than through environment
 * variables. That makes it load-bearing, and it drifted: this release renamed two routing keys and
 * added three lifetime keys, and the template still carried the old names. A deployment built from
 * the stale template would have started cleanly and ignored every one of those settings, because
 * Spring Boot does not fail on unknown properties.</p>
 *
 * <p>These assertions are deliberately about <em>key presence and value shape</em>, not behaviour —
 * behaviour is covered elsewhere. The point is to fail the build when template and code disagree.</p>
 */
class ConfigurationTemplateSpec extends Specification {

    private static File resolve(String path) {
        def candidates = [new File(path), new File("../$path")]
        def file = candidates.find { it.exists() }
        assert file != null : "$path not found from ${new File('.').absolutePath}"
        return file
    }

    /**
     * Extracts the structural DDL of {@code user_verification_token} with comments stripped, so the
     * comparison is about columns, keys and constraints rather than wording.
     */
    private static List<String> structuralDdl(String path) {
        def text = resolve(path).text
        int start = text.indexOf('CREATE TABLE IF NOT EXISTS `user_verification_token`')
        if (start < 0) {
            return null
        }
        int end = text.indexOf('COLLATE = utf8mb4_unicode_ci;', start)
        return text.substring(start, end).readLines()
                .collect { it.trim() }
                .findAll { it && !it.startsWith('--') && !it.startsWith('COMMENT ') }
                .collect { it.replaceAll(/COMMENT '[^']*'/, '').replaceAll(/\s+/, ' ').trim() }
                .findAll { it }
    }

    private static Properties loadTemplate() {
        def candidates = [new File("../application.properties.template"),
                          new File("application.properties.template")]
        def file = candidates.find { it.exists() }
        assert file != null : "application.properties.template not found from " +
                new File('.').absolutePath
        def properties = new Properties()
        file.withInputStream { properties.load(it) }
        return properties
    }

    @Unroll
    def "the template configures #key"() {
        expect: "every key the application reads is present in the blueprint"
        loadTemplate().getProperty(key) != null

        where:
        key << [
                'routing.email-confirmation.endpoint',
                'routing.email-confirmation.token-parameter',
                'routing.password-reset.endpoint',
                'routing.password-reset.token-parameter',
                'qbic.verification-token.confirmation-lifetime',
                'qbic.verification-token.reset-lifetime',
                'qbic.verification-token.set-password-lifetime',
        ]
    }

    @Unroll
    def "the template no longer carries the removed key #key"() {
        expect: "a stale key silently does nothing at runtime, which is worse than an error"
        loadTemplate().getProperty(key) == null

        where:
        key << [
                'routing.email-confirmation.confirmation-parameter',
                'routing.password-reset.reset-parameter',
        ]
    }

    def "the template pins the confirmation link to the route that consumes tokens"() {
        expect: "not /login — that route no longer confirms anything"
        loadTemplate().getProperty('routing.email-confirmation.endpoint') == '/registration/confirm'
    }

    def "the template uses the token parameter name the application expects"() {
        expect:
        loadTemplate().getProperty('routing.email-confirmation.token-parameter') == 'token'
        loadTemplate().getProperty('routing.password-reset.token-parameter') == 'token'
    }

    /**
     * <b>The second-factor tables must exist in both paths (MILESTONE-MFA).</b>
     *
     * <p>Same drift this class exists to catch, with a sharper consequence. {@code ddl-auto} is
     * <em>none</em> in {@code application.properties}, so Hibernate never creates these tables: a fresh
     * install built from {@code complete-schema.sql} is the only way a new deployment gets them. While
     * the MFA tables lived only in {@code sql/migrations/drafts/}, a fresh installation would have
     * booted with a login path querying a table that does not exist — and the failure would appear at
     * the first sign-in, not at startup.</p>
     *
     * <p>Asserted per table, by name, rather than as one comparison: the incremental script adds its
     * foreign keys conditionally (a pre-existing database may have a {@code users} table with a
     * different collation), so the two files are legitimately not byte-identical. What must not drift
     * is <b>existence and column set</b>.</p>
     */
    @Unroll
    def "complete-schema.sql creates #table, so a fresh install has the second-factor storage"() {
        given:
        def schema = resolve('sql/complete-schema.sql').text

        expect: 'the table is created on the fresh-install path'
        schema.contains("CREATE TABLE IF NOT EXISTS `${table}`".toString())

        and: 'and every column the entity maps is present'
        columns.every { column -> schema.contains("`${column}`".toString()) }

        where:
        table                 | columns
        'user_second_factor'  | ['userId', 'type', 'secretCiphertext', 'webauthnCredential',
                                 'credentialId', 'signatureCount', 'displayName', 'createdAt',
                                 'lastUsedAt', 'lastAcceptedStep', 'disabledAt']
        'user_recovery_code'  | ['userId', 'codeHash', 'createdAt', 'usedAt', 'invalidatedAt']
        'user_mfa_grace'      | ['userId', 'startedAt', 'graceUntil', 'reminderDueSentAt',
                                 'reminderFinalSentAt']
        'mfa_audit_event'     | ['userId', 'actorId', 'event', 'outcome', 'factorId', 'origin',
                                 'occurredAt']
    }

    def "the audit table carries no foreign key, so a user deletion cannot erase evidence"() {
        given:
        def text = resolve('sql/complete-schema.sql').text
        int start = text.indexOf('CREATE TABLE IF NOT EXISTS `mfa_audit_event`')
        int end = text.indexOf('COLLATE = utf8mb4_unicode_ci;', start)
        def block = text.substring(start, end)

        expect: 'no FK on the audit table — deliberate, and easy to "helpfully" add back'
        !block.contains('FOREIGN KEY')

        and: 'while the factor tables do keep theirs, so orphan factors cannot accumulate'
        text.contains('FK_user_second_factor_user')
        text.contains('FK_user_recovery_code_user')
        text.contains('FK_user_mfa_grace_user')
    }

    def "the promoted migration and complete-schema.sql define the same table"() {
        given: "a fresh install is built from complete-schema.sql, an upgraded one from the migration"
        def migration = structuralDdl('sql/migrations/auth-flow-hardening.sql')
        def schema = structuralDdl('sql/complete-schema.sql')

        expect: "the two paths must produce the same table, or fresh and upgraded installs diverge"
        migration != null
        schema != null
        migration == schema
    }

    @Unroll
    def "the template's #key default is within the AUTH-R-05 bound"() {
        given: "the defaults the template ships must be valid, or a fresh deployment cannot start"
        def value = java.time.Duration.parse(loadTemplate().getProperty(key))

        expect:
        value <= max
        !value.isZero() && !value.isNegative()

        where:
        key                                             | max
        'qbic.verification-token.confirmation-lifetime' | java.time.Duration.ofHours(1)
        'qbic.verification-token.reset-lifetime'        | java.time.Duration.ofMinutes(15)
        'qbic.verification-token.set-password-lifetime' | java.time.Duration.ofHours(1)
    }
}
