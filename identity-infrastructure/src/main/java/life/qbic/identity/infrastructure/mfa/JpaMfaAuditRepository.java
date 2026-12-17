package life.qbic.identity.infrastructure.mfa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import life.qbic.identity.domain.model.mfa.MfaAuditEvent;
import life.qbic.identity.domain.repository.MfaAuditRepository;
import org.springframework.stereotype.Repository;

/**
 * <b>JPA adapter for the second-factor audit trail (AUTH-R-04)</b>
 *
 * <p>Append-only: this class exposes no update or delete, and the entity is never mutated after
 * construction. Written against {@code persist} rather than {@code merge} on purpose — a merge would
 * make an "update" a single typing mistake away, and an audit row that can be rewritten is not
 * evidence.</p>
 *
 * <p>The failure policy lives one layer up, in {@code MfaAuditTrail}, not here: this adapter is allowed
 * to throw, because a persistence adapter should report its own failure honestly. The application
 * service is where the decision "this must not lock users out" belongs.</p>
 *
 * @since 1.0.0
 */
@Repository
public class JpaMfaAuditRepository implements MfaAuditRepository {

  private final jakarta.persistence.EntityManager entityManager;

  public JpaMfaAuditRepository(jakarta.persistence.EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  @Override
  public void append(MfaAuditEvent event) {
    entityManager.persist(new MfaAuditEventEntity(event));
  }

  /**
   * One recorded event. Insert-only.
   *
   * <p>Public because a persistence spec in another module registers it explicitly with the test
   * {@code MetadataSources}; mapping it is the point of that spec, so hiding the type would only force
   * a reflection workaround.</p>
   */
  @Entity
  @Table(name = "mfa_audit_event")
  public static class MfaAuditEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false)
    private Long id;

    @Column(name = "userId", nullable = false, length = 255)
    private String userId;

    @Column(name = "actorId", nullable = false, length = 255)
    private String actorId;

    @Column(name = "event", nullable = false, length = 48)
    private String event;

    @Column(name = "outcome", nullable = false, length = 16)
    private String outcome;

    @Column(name = "factorId")
    private Long factorId;

    @Column(name = "origin", length = 64)
    private String origin;

    @Column(name = "occurredAt", nullable = false)
    private Instant occurredAt;

    protected MfaAuditEventEntity() {
      // for JPA
    }

    MfaAuditEventEntity(MfaAuditEvent source) {
      this.userId = source.userId();
      this.actorId = source.actorId();
      this.event = source.event().stored();
      this.outcome = source.outcome().stored();
      this.factorId = source.factorId();
      this.origin = source.origin();
      this.occurredAt = source.occurredAt();
    }

    Long getId() {
      return id;
    }

    String getUserId() {
      return userId;
    }

    String getActorId() {
      return actorId;
    }

    String getEvent() {
      return event;
    }

    String getOutcome() {
      return outcome;
    }

    Long getFactorId() {
      return factorId;
    }

    String getOrigin() {
      return origin;
    }

    Instant getOccurredAt() {
      return occurredAt;
    }
  }
}
