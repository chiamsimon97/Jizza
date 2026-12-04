package com.jizza.platform.usecase.webauto;

import com.jizza.engine.api.audit.AuditLog;
import com.jizza.engine.api.authz.Access;
import com.jizza.engine.api.enums.ActorType;
import com.jizza.engine.api.util.Json;
import com.jizza.engine.api.webauto.RecordWithJizza;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Record with Jizza for the person: the video, pictures and suggestions of their recordings. */
@Service
public class RecordWithJizzaUseCase {

  private final RecordWithJizza jizza;
  private final AuditLog audit;

  public RecordWithJizzaUseCase(RecordWithJizza jizza, AuditLog audit) {
    this.jizza = jizza;
    this.audit = audit;
  }

  public RecordWithJizza.Status status() {
    return jizza.status();
  }

  public RecordWithJizza.Media media(Access access, UUID recordingId) {
    return jizza.media(access, recordingId);
  }

  public byte[] segment(Access access, UUID recordingId, int idx) {
    return jizza.segment(access, recordingId, idx);
  }

  public byte[] frame(Access access, UUID recordingId, int idx) {
    return jizza.frame(access, recordingId, idx);
  }

  public RecordWithJizza.Media analyse(Access access, UUID recordingId) {
    RecordWithJizza.Media media = jizza.analyse(access, recordingId);
    audit.record(access.userId(), ActorType.USER, null, "webauto.jizza.analyse_again",
        "recording:" + recordingId, Json.obj());
    return media;
  }

  public RecordWithJizza.Media dismiss(Access access, UUID recordingId, UUID suggestionId) {
    RecordWithJizza.Media media = jizza.dismiss(access, recordingId, suggestionId);
    audit.record(access.userId(), ActorType.USER, null, "webauto.jizza.dismissed",
        "recording:" + recordingId, Json.obj().put("suggestionId", suggestionId.toString()));
    return media;
  }
}
