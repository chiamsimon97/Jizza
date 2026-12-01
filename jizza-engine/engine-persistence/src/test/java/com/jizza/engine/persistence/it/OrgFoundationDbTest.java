package com.jizza.engine.persistence.it;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The organization foundation (V100): one root unit per account, only the root is a company or a
 * household, units and seats are archived rather than deleted, the change log is append-only (and
 * still goes with its account), and a person who deletes their Jizza account leaves their seat and
 * the history under the name the organization knew them by.
 */
@org.junit.jupiter.api.condition.EnabledIf(value = "com.jizza.engine.persistence.support.TestDatabase#available", disabledReason = "no PostgreSQL available")
class OrgFoundationDbTest extends PostgresIntegrationTest {

  @PersistenceContext
  private EntityManager em;

  private UUID user() {
    return (UUID) em.createNativeQuery("insert into users (email, password_hash) values (:e, 'x') returning id")
        .setParameter("e", "org-" + UUID.randomUUID() + "@jizza.local").getSingleResult();
  }

  private UUID organization(UUID owner) {
    return (UUID) em.createNativeQuery("insert into workspaces (name, type, created_by_user_id) values ('Acme Soft', 'organization', :u) returning id")
        .setParameter("u", owner).getSingleResult();
  }

  private UUID unit(UUID ws, UUID parent, String kind, String name) {
    UUID id = UUID.randomUUID();
    return (UUID) em.createNativeQuery("""
        insert into org_unit (id, workspace_id, parent_id, kind, name, path)
        values (:id, :w, :p, :k, :n, '/' || cast(:id as text) || '/') returning id""")
        .setParameter("id", id).setParameter("w", ws).setParameter("p", parent).setParameter("k", kind)
        .setParameter("n", name).getSingleResult();
  }

  private UUID level(UUID ws, int rank) {
    return (UUID) em.createNativeQuery("insert into org_level (workspace_id, rank, name, starting_scope) values (:w, :r, 'L', 'unit') returning id")
        .setParameter("w", ws).setParameter("r", rank).getSingleResult();
  }

  private UUID position(UUID ws, UUID level, String name) {
    return (UUID) em.createNativeQuery("insert into org_position (workspace_id, name, level_id, scope) values (:w, :n, :l, 'unit') returning id")
        .setParameter("w", ws).setParameter("n", name).setParameter("l", level).getSingleResult();
  }

  private UUID seat(UUID ws, UUID unit, UUID position, UUID holder, String holderName) {
    return (UUID) em.createNativeQuery("""
        insert into org_seat (workspace_id, unit_id, position_id, title, holder_user_id, holder_name)
        values (:w, :u, :p, 'Engineer', :h, :n) returning id""")
        .setParameter("w", ws).setParameter("u", unit).setParameter("p", position)
        .setParameter("h", holder).setParameter("n", holderName).getSingleResult();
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
  void anAccountHasExactlyOneRootAndOnlyTheRootIsACompanyOrAHousehold() {
    UUID owner = user();
    UUID ws = organization(owner);
    UUID root = unit(ws, null, "company", "Acme Soft");
    assertThat(refused(() -> unit(ws, null, "company", "Second root"))).contains("org_unit_one_root");
    assertThat(refused(() -> unit(ws, null, "team", "Rootless team"))).contains("org_unit_check");
    assertThat(refused(() -> unit(ws, root, "company", "Company below"))).contains("org_unit_check");
    assertThat(unit(ws, root, "department", "Engineering")).isNotNull();
    // Another account has its own root.
    assertThat(unit(organization(owner), null, "household", "Joshi")).isNotNull();
  }

  @Test
  void levelRanksAreUniqueAndAUnitWithSeatsCannotBeDeleted() {
    UUID owner = user();
    UUID ws = organization(owner);
    UUID root = unit(ws, null, "company", "Acme Soft");
    UUID l1 = level(ws, 1);
    assertThat(refused(() -> level(ws, 1))).contains("org_level_workspace_id_rank_key");
    UUID p = position(ws, l1, "Engineer");
    assertThat(refused(() -> position(ws, l1, "engineer"))).contains("org_position_name_idx");
    seat(ws, root, p, null, null);
    assertThat(refused(() -> em.createNativeQuery("delete from org_unit where id = :u")
        .setParameter("u", root).executeUpdate())).contains("org_seat_unit_id_fkey");
    assertThat(refused(() -> em.createNativeQuery("delete from org_level where id = :l")
        .setParameter("l", l1).executeUpdate())).contains("org_position_level_id_fkey");
  }

  @Test
  void theChangeLogIsAppendOnlyButGoesWithItsAccount() {
    UUID owner = user();
    UUID ws = organization(owner);
    em.createNativeQuery("insert into org_change_log (workspace_id, actor_user_id, actor_name, kind, target) values (:w, :u, 'Anita Rao', 'unit_created', 'Engineering')")
        .setParameter("w", ws).setParameter("u", owner).executeUpdate();
    assertThat(refused(() -> em.createNativeQuery("update org_change_log set target = 'x' where workspace_id = :w")
        .setParameter("w", ws).executeUpdate())).contains("never changed or removed");
    assertThat(refused(() -> em.createNativeQuery("delete from org_change_log where workspace_id = :w")
        .setParameter("w", ws).executeUpdate())).contains("never changed or removed");
    em.createNativeQuery("insert into org_settings (workspace_id) values (:w)").setParameter("w", ws).executeUpdate();
    em.createNativeQuery("delete from workspaces where id = :w").setParameter("w", ws).executeUpdate();
    assertThat(count("select count(*) from org_change_log where workspace_id = ?1", ws)).isZero();
    assertThat(count("select count(*) from org_settings where workspace_id = ?1", ws)).isZero();
  }

  @Test
  void aPersonWhoDeletesTheirAccountLeavesTheirSeatAndTheirNameInHistory() {
    UUID owner = user();
    UUID rahul = user();
    UUID ws = organization(owner);
    UUID root = unit(ws, null, "company", "Acme Soft");
    UUID p = position(ws, level(ws, 5), "Software Engineer");
    UUID seat = seat(ws, root, p, rahul, "Rahul Singh");
    em.createNativeQuery("insert into org_member_profile (workspace_id, user_id, display_name) values (:w, :u, 'Rahul Singh')")
        .setParameter("w", ws).setParameter("u", rahul).executeUpdate();
    em.createNativeQuery("insert into org_change_log (workspace_id, actor_user_id, actor_name, kind, target) values (:w, :u, 'Rahul Singh', 'seat_changed', 'x')")
        .setParameter("w", ws).setParameter("u", rahul).executeUpdate();

    em.createNativeQuery("delete from users where id = :u").setParameter("u", rahul).executeUpdate();
    em.flush();

    assertThat(count("select count(*) from org_seat where id = ?1 and holder_user_id is null", seat)).isEqualTo(1);
    assertThat(count("select count(*) from org_change_log where workspace_id = ?1 and actor_user_id is null and actor_name = 'Rahul Singh'", ws))
        .isEqualTo(1);
    assertThat(count("select count(*) from org_member_profile where workspace_id = ?1", ws)).isZero();
  }

  @Test
  void aSeatInvitationOnlyPointsAtItsSeatAndLetsGoWhenTheSeatIsRemoved() {
    UUID owner = user();
    UUID ws = organization(owner);
    UUID root = unit(ws, null, "company", "Acme Soft");
    UUID p = position(ws, level(ws, 5), "QA Engineer");
    UUID seat = seat(ws, root, p, null, null);
    UUID invitation = (UUID) em.createNativeQuery("""
        insert into workspace_invitations (workspace_id, email, role, invited_by_user_id, expires_at, seat_id)
        values (:w, 'kavya@acme.test', 'user', :u, now() + interval '7 days', :s) returning id""")
        .setParameter("w", ws).setParameter("u", owner).setParameter("s", seat).getSingleResult();
    em.createNativeQuery("update org_unit set head_seat_id = :s where id = :u").setParameter("s", seat)
        .setParameter("u", root).executeUpdate();
    em.createNativeQuery("update org_unit set head_seat_id = null where id = :u").setParameter("u", root).executeUpdate();
    em.createNativeQuery("delete from org_seat where id = :s").setParameter("s", seat).executeUpdate();
    em.flush();
    assertThat(count("select count(*) from workspace_invitations where id = ?1 and seat_id is null", invitation))
        .isEqualTo(1);
  }

  @Test
  void aPositionsGrantsAreAListOfObjectsEachNamingAPermission() {
    UUID owner = user();
    UUID ws = organization(owner);
    UUID l = level(ws, 1);
    java.util.function.Function<String, UUID> make = grants -> (UUID) em.createNativeQuery(
        "insert into org_position (workspace_id, name, level_id, scope, grants) "
            + "values (:w, :n, :l, 'unit', cast(:g as jsonb)) returning id")
        .setParameter("w", ws).setParameter("n", "P" + UUID.randomUUID()).setParameter("l", l)
        .setParameter("g", grants).getSingleResult();
    assertThat(make.apply("[]")).isNotNull();
    assertThat(make.apply("[{\"permission\": \"job_post\"}, {\"permission\": \"org_tree_view\", \"scope\": \"org\"}]"))
        .isNotNull();
    assertThat(refused(() -> make.apply("{}"))).contains("org_position_grants_shape");
    assertThat(refused(() -> make.apply("[\"job_post\"]"))).contains("org_position_grants_shape");
    assertThat(refused(() -> make.apply("[{\"scope\": \"org\"}]"))).contains("org_position_grants_shape");
  }
}
