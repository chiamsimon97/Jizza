package com.jizza.engine.persistence.it;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Jobs (V103): a job number is unique in its account, events and comments can be added but never
 * changed or removed (except when the account or the job itself goes), a person who deletes their
 * Jizza account leaves the name the organization knew them by, and an organization's files stay
 * while a person's own files go with them.
 */
@org.junit.jupiter.api.condition.EnabledIf(value = "com.jizza.engine.persistence.support.TestDatabase#available", disabledReason = "no PostgreSQL available")
class OrgJobDbTest extends PostgresIntegrationTest {

  @PersistenceContext
  private EntityManager em;

  private UUID user() {
    return (UUID) em.createNativeQuery("insert into users (email, password_hash) values (:e, 'x') returning id")
        .setParameter("e", "job-" + UUID.randomUUID() + "@jizza.local").getSingleResult();
  }

  private UUID account(UUID owner) {
    return (UUID) em.createNativeQuery("insert into workspaces (name, type, created_by_user_id) values ('Acme', 'organization', :u) returning id")
        .setParameter("u", owner).getSingleResult();
  }

  private UUID unit(UUID ws) {
    UUID unit = UUID.randomUUID();
    em.createNativeQuery("insert into org_unit (id, workspace_id, kind, name, path) values (:id, :w, 'company', 'Acme', '/' || cast(:id as text) || '/')")
        .setParameter("id", unit).setParameter("w", ws).executeUpdate();
    return unit;
  }

  private UUID blueprint(UUID ws, UUID unit) {
    UUID bp = (UUID) em.createNativeQuery("""
        insert into org_blueprint (workspace_id, owner_unit_id, name, kind, status, current_version, number_prefix, created_by_name)
        values (:w, :u, 'Feature idea', 'company', 'published', 1, 'JOB', 'Anita Rao') returning id""")
        .setParameter("w", ws).setParameter("u", unit).getSingleResult();
    em.createNativeQuery("""
        insert into org_blueprint_version (workspace_id, blueprint_id, version, published_at, published_by_name)
        values (:w, :b, 1, now(), 'Anita Rao')""").setParameter("w", ws).setParameter("b", bp).executeUpdate();
    return bp;
  }

  private UUID job(UUID ws, UUID bp, String number, UUID poster) {
    return (UUID) em.createNativeQuery("""
        insert into org_job (workspace_id, number_text, blueprint_id, blueprint_version, title, posted_by_user_id, posted_by_name)
        values (:w, :n, :b, 1, 'A job', :p, 'Sanjay Iyer') returning id""")
        .setParameter("w", ws).setParameter("n", number).setParameter("b", bp).setParameter("p", poster).getSingleResult();
  }

  private int count(String sql, Object... params) {
    var q = em.createNativeQuery(sql);
    for (int i = 0; i < params.length; i++) q.setParameter(i + 1, params[i]);
    return ((Number) q.getSingleResult()).intValue();
  }

  private String refused(Runnable statement) {
    em.createNativeQuery("savepoint refused").executeUpdate();
    try {
      statement.run();
    } catch (RuntimeException e) {
      em.createNativeQuery("rollback to savepoint refused").executeUpdate();
      Throwable t = e;
      StringBuilder all = new StringBuilder();
      while (t != null) {
        all.append(t.getMessage()).append(' ');
        t = t.getCause();
      }
      return all.toString();
    }
    throw new AssertionError("the statement was accepted");
  }

  @Test
  void aJobNumberIsUniqueInItsAccountAndTheStatusAndClosingAgree() {
    UUID owner = user();
    UUID ws = account(owner);
    UUID bp = blueprint(ws, unit(ws));
    job(ws, bp, "JOB-1", owner);
    assertThat(refused(() -> job(ws, bp, "JOB-1", owner))).contains("org_job_workspace_id_number_text_key");
    assertThat(refused(() -> em.createNativeQuery("update org_job set status = 'done' where workspace_id = :w")
        .setParameter("w", ws).executeUpdate())).contains("org_job_check");
    assertThat(refused(() -> em.createNativeQuery("update org_job set priority = 'galaxy' where workspace_id = :w")
        .setParameter("w", ws).executeUpdate())).contains("priority");
    UUID other = account(user());
    UUID otherBp = blueprint(other, unit(other));
    assertThat(job(other, otherBp, "JOB-1", null)).as("another account may use the same number").isNotNull();
  }

  @Test
  void eventsAndCommentsAreAppendOnlyButGoWithTheirJobAndTheirAuthorMayLeave() {
    UUID owner = user();
    UUID author = user();
    UUID ws = account(owner);
    UUID bp = blueprint(ws, unit(ws));
    UUID job = job(ws, bp, "JOB-1", author);
    em.createNativeQuery("insert into org_job_event (workspace_id, job_id, actor_user_id, actor_name, kind) values (:w, :j, :u, 'Sanjay Iyer', 'posted')")
        .setParameter("w", ws).setParameter("j", job).setParameter("u", author).executeUpdate();
    em.createNativeQuery("insert into org_job_comment (workspace_id, job_id, author_user_id, author_name, body) values (:w, :j, :u, 'Sanjay Iyer', 'Please hurry')")
        .setParameter("w", ws).setParameter("j", job).setParameter("u", author).executeUpdate();
    assertThat(refused(() -> em.createNativeQuery("update org_job_event set kind = 'x' where job_id = :j").setParameter("j", job).executeUpdate()))
        .contains("never changed or removed");
    assertThat(refused(() -> em.createNativeQuery("delete from org_job_event where job_id = :j").setParameter("j", job).executeUpdate()))
        .contains("never changed or removed");
    assertThat(refused(() -> em.createNativeQuery("update org_job_comment set body = 'x' where job_id = :j").setParameter("j", job).executeUpdate()))
        .contains("never changed or removed");
    assertThat(refused(() -> em.createNativeQuery("delete from org_job_comment where job_id = :j").setParameter("j", job).executeUpdate()))
        .contains("never changed or removed");

    // The author deletes their Jizza account: both stay and still carry the name.
    em.createNativeQuery("delete from users where id = :u").setParameter("u", author).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from org_job_event where job_id = ?1 and actor_user_id is null and actor_name = 'Sanjay Iyer'", job)).isEqualTo(1);
    assertThat(count("select count(*) from org_job_comment where job_id = ?1 and author_user_id is null and author_name = 'Sanjay Iyer'", job)).isEqualTo(1);
    assertThat(count("select count(*) from org_job where id = ?1 and posted_by_user_id is null and posted_by_name = 'Sanjay Iyer'", job)).isEqualTo(1);

    // Removing the account takes the job and its history with it.
    em.createNativeQuery("delete from workspaces where id = :w").setParameter("w", ws).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from org_job_event where job_id = ?1", job)).isZero();
    assertThat(count("select count(*) from org_job_comment where job_id = ?1", job)).isZero();
    assertThat(count("select count(*) from org_job where id = ?1", job)).isZero();
  }

  @Test
  void anOrganizationsFileOutlivesItsUploaderButAPersonsOwnFilesGoWithThem() {
    UUID owner = user();
    UUID uploader = user();
    UUID ws = account(owner);
    UUID bp = blueprint(ws, unit(ws));
    UUID job = job(ws, bp, "JOB-1", owner);
    UUID shared = (UUID) em.createNativeQuery("insert into files (user_id, workspace_id, storage_ref, filename) values (:u, :w, 'ref-1', 'spec.pdf') returning id")
        .setParameter("u", uploader).setParameter("w", ws).getSingleResult();
    UUID personal = (UUID) em.createNativeQuery("insert into files (user_id, storage_ref, filename) values (:u, 'ref-2', 'mine.pdf') returning id")
        .setParameter("u", uploader).getSingleResult();
    em.createNativeQuery("insert into org_job_file (workspace_id, job_id, file_id, added_by_user_id, added_by_name) values (:w, :j, :f, :u, 'Sanjay Iyer')")
        .setParameter("w", ws).setParameter("j", job).setParameter("f", shared).setParameter("u", uploader).executeUpdate();
    assertThat(refused(() -> em.createNativeQuery("insert into files (storage_ref, filename) values ('ref-3', 'orphan.pdf')").executeUpdate()))
        .contains("files_owner_check");

    em.createNativeQuery("delete from users where id = :u").setParameter("u", uploader).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from files where id = ?1 and user_id is null and workspace_id = ?2", shared, ws)).isEqualTo(1);
    assertThat(count("select count(*) from org_job_file where file_id = ?1 and added_by_user_id is null and added_by_name = 'Sanjay Iyer'", shared)).isEqualTo(1);
    assertThat(count("select count(*) from files where id = ?1", personal)).isZero();

    // The file goes when the account does.
    em.createNativeQuery("delete from workspaces where id = :w").setParameter("w", ws).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from files where id = ?1", shared)).isZero();
  }
}
