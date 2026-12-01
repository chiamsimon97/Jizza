package com.jizza.engine.persistence.it;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Blueprints and versions (V102): at most one draft per blueprint, a published version is frozen but
 * goes with its blueprint or account, and a person who deletes their Jizza account leaves the name
 * the organization knew them by on what they published.
 */
@org.junit.jupiter.api.condition.EnabledIf(value = "com.jizza.engine.persistence.support.TestDatabase#available", disabledReason = "no PostgreSQL available")
class OrgBlueprintDbTest extends PostgresIntegrationTest {

  @PersistenceContext
  private EntityManager em;

  private UUID user() {
    return (UUID) em.createNativeQuery("insert into users (email, password_hash) values (:e, 'x') returning id")
        .setParameter("e", "bp-" + UUID.randomUUID() + "@jizza.local").getSingleResult();
  }

  private UUID[] account(UUID owner) {
    UUID ws = (UUID) em.createNativeQuery("insert into workspaces (name, type, created_by_user_id) values ('Acme', 'organization', :u) returning id")
        .setParameter("u", owner).getSingleResult();
    UUID unit = UUID.randomUUID();
    em.createNativeQuery("insert into org_unit (id, workspace_id, kind, name, path) values (:id, :w, 'company', 'Acme', '/' || cast(:id as text) || '/')")
        .setParameter("id", unit).setParameter("w", ws).executeUpdate();
    return new UUID[] {ws, unit};
  }

  private UUID blueprint(UUID ws, UUID unit, String name, String status, Integer current) {
    return (UUID) em.createNativeQuery("""
        insert into org_blueprint (workspace_id, owner_unit_id, name, kind, status, current_version, number_prefix, created_by_name)
        values (:w, :u, :n, 'company', :s, :c, 'JOB', 'Anita Rao') returning id""")
        .setParameter("w", ws).setParameter("u", unit).setParameter("n", name).setParameter("s", status)
        .setParameter("c", current).getSingleResult();
  }

  private void version(UUID ws, UUID bp, int version, boolean published, UUID by) {
    em.createNativeQuery("""
        insert into org_blueprint_version (workspace_id, blueprint_id, version, published_at, published_by_user_id, published_by_name)
        values (:w, :b, :v, case when :p then now() end, :by, case when :p then 'Anita Rao' end)""")
        .setParameter("w", ws).setParameter("b", bp).setParameter("v", version).setParameter("p", published)
        .setParameter("by", by).executeUpdate();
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
  void aBlueprintHasAtMostOneDraftAndANameIsUniqueWhileInUse() {
    UUID owner = user();
    UUID[] a = account(owner);
    UUID bp = blueprint(a[0], a[1], "Feature idea", "published", 1);
    version(a[0], bp, 1, true, owner);
    version(a[0], bp, 2, false, null);
    assertThat(refused(() -> version(a[0], bp, 3, false, null))).contains("org_blueprint_one_draft");
    assertThat(refused(() -> version(a[0], bp, 1, true, owner))).contains("org_blueprint_version_blueprint_id_version_key");
    assertThat(refused(() -> blueprint(a[0], a[1], "feature IDEA", "draft", null))).contains("org_blueprint_name_idx");
    // An archived blueprint frees its name.
    UUID old = blueprint(a[0], a[1], "Old", "archived", null);
    assertThat(old).isNotNull();
    em.createNativeQuery("update org_blueprint set status = 'archived' where id = :b").setParameter("b", bp).executeUpdate();
    assertThat(blueprint(a[0], a[1], "Feature idea", "draft", null)).isNotNull();
  }

  @Test
  void aBlueprintIsPublishedExactlyWhenItHasACurrentVersionAndRefusesBadPrefixesAndKinds() {
    UUID owner = user();
    UUID[] a = account(owner);
    assertThat(refused(() -> blueprint(a[0], a[1], "A", "published", null))).contains("org_blueprint_check");
    assertThat(refused(() -> blueprint(a[0], a[1], "B", "draft", 1))).contains("org_blueprint_check");
    assertThat(refused(() -> em.createNativeQuery("""
        insert into org_blueprint (workspace_id, owner_unit_id, name, kind, number_prefix, created_by_name)
        values (:w, :u, 'C', 'company', 'bad prefix', 'x')""").setParameter("w", a[0]).setParameter("u", a[1]).executeUpdate()))
        .contains("number_prefix");
    assertThat(refused(() -> em.createNativeQuery("""
        insert into org_blueprint (workspace_id, owner_unit_id, name, kind, number_prefix, created_by_name)
        values (:w, :u, 'D', 'galaxy', 'JOB', 'x')""").setParameter("w", a[0]).setParameter("u", a[1]).executeUpdate()))
        .contains("kind");
  }

  @Test
  void aPublishedVersionIsFrozenButGoesWithItsBlueprintAndItsPublisherMayLeave() {
    UUID owner = user();
    UUID publisher = user();
    UUID[] a = account(owner);
    UUID bp = blueprint(a[0], a[1], "Feature idea", "published", 1);
    version(a[0], bp, 1, true, publisher);
    assertThat(refused(() -> em.createNativeQuery("update org_blueprint_version set graph = '{}'::jsonb where blueprint_id = :b")
        .setParameter("b", bp).executeUpdate())).contains("never changed or removed");
    assertThat(refused(() -> em.createNativeQuery("delete from org_blueprint_version where blueprint_id = :b")
        .setParameter("b", bp).executeUpdate())).contains("never changed or removed");
    // A draft changes freely.
    UUID draftOwner = user();
    UUID[] b = account(draftOwner);
    UUID bp2 = blueprint(b[0], b[1], "Draft one", "draft", null);
    version(b[0], bp2, 1, false, null);
    assertThat(em.createNativeQuery("update org_blueprint_version set graph = '{\"nodes\":[]}'::jsonb where blueprint_id = :b")
        .setParameter("b", bp2).executeUpdate()).isEqualTo(1);

    // The publisher deletes their Jizza account: the version stays and still names them.
    em.createNativeQuery("delete from users where id = :u").setParameter("u", publisher).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from org_blueprint_version where blueprint_id = ?1 and published_by_user_id is null "
        + "and published_by_name = 'Anita Rao'", bp)).isEqualTo(1);
    // Removing the account takes its blueprints and versions with it.
    em.createNativeQuery("delete from workspaces where id = :w").setParameter("w", a[0]).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from org_blueprint_version where blueprint_id = ?1", bp)).isZero();
    assertThat(count("select count(*) from org_blueprint where id = ?1", bp)).isZero();
  }
}
