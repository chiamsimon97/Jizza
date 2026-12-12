package com.jizza.engine.security.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jizza.engine.api.crypto.KeyProvider;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.persistence.entity.AuditLogEntity;
import com.jizza.engine.persistence.repository.AuditLogRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class KeyedAuditChainTest {

  private final UUID user = UUID.randomUUID();
  private final List<AuditLogEntity> rows = new ArrayList<>();
  private AuditLogRepository repository;

  private final KeyProvider keys = new KeyProvider() {
    private final SecretKey k1 = new SecretKeySpec(new byte[32], "AES");
    @Override public SecretKey masterKey() { return k1; }
    @Override public String activeKeyId() { return "k1"; }
    @Override public SecretKey keyById(String id) {
      if (!"k1".equals(id)) throw new IllegalStateException("no key " + id);
      return k1;
    }
  };

  @BeforeEach
  void setUp() {
    repository = mock(AuditLogRepository.class);
    when(repository.save(any())).thenAnswer(inv -> {
      AuditLogEntity e = inv.getArgument(0);
      e.setId(UUID.randomUUID());
      rows.add(e);
      return e;
    });
    when(repository.findFirstByUserIdOrderBySeqDesc(user))
        .thenAnswer(inv -> rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(rows.size() - 1)));
    when(repository.findByUserIdOrderBySeqAsc(user)).thenAnswer(inv -> List.copyOf(rows));
  }

  /** An entry written before the chain was keyed, exactly as the old code wrote it. */
  private void legacyEntry(String action) {
    String prev = rows.isEmpty() ? AuditHash.GENESIS : rows.get(rows.size() - 1).getHash();
    Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
    AuditLogEntity e = new AuditLogEntity();
    e.setId(UUID.randomUUID());
    e.setUserId(user);
    e.setActorType(ActorType.USER);
    e.setActorId(user);
    e.setAction(action);
    e.setTarget("t");
    e.setPrevHash(prev);
    e.setCreatedAt(at);
    e.setHash(AuditHash.compute(prev, user, ActorType.USER, user, action, "t", null, at));
    rows.add(e);
  }

  @Test
  void newEntriesAreKeyedAndAnOldUnkeyedChainStillVerifies() {
    legacyEntry("auth.login");
    legacyEntry("tool.call");
    HashChainAuditLog audit = new HashChainAuditLog(repository, keys);

    audit.record(user, ActorType.USER, user, "run.start", "t", null);

    assertThat(rows.get(2).getHashKeyId()).isEqualTo("k1");
    assertThat(audit.verifyChain(user)).isEmpty();
  }

  @Test
  void anEditRecomputedWithoutTheKeyIsCaught() {
    HashChainAuditLog audit = new HashChainAuditLog(repository, keys);
    audit.record(user, ActorType.USER, user, "auth.login", "t", null);
    audit.record(user, ActorType.USER, user, "money.sent", "t", null);

    // Someone with database access edits the second entry and recomputes its hash the old,
    // unkeyed way, as anyone could.
    AuditLogEntity edited = rows.get(1);
    edited.setAction("nothing.happened");
    edited.setHash(AuditHash.compute(edited.getPrevHash(), user, ActorType.USER, user,
        "nothing.happened", "t", null, edited.getCreatedAt()));

    assertThat(audit.verifyChain(user)).contains(edited.getId());
    // Dropping the key id to pass it off as an old entry does not help either.
    edited.setHashKeyId(null);
    assertThat(audit.verifyChain(user)).contains(edited.getId());
  }

  @Test
  void theKeyedHashSeparatesFieldsUnambiguously() {
    SecretKey key = AuditHash.chainKey(keys.masterKey());
    Instant at = Instant.EPOCH;
    String a = AuditHash.computeKeyed(key, null, user, ActorType.USER, user, "a|b", "c", null, at);
    String b = AuditHash.computeKeyed(key, null, user, ActorType.USER, user, "a", "b|c", null, at);
    assertThat(a).isNotEqualTo(b);
  }
}
