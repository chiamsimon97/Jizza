package com.jizza.platform.usecase.cato.structure;

import com.fasterxml.jackson.databind.JsonNode;
import com.jizza.engine.api.enums.DataClassification;
import com.jizza.engine.api.memory.Actor;
import com.jizza.engine.api.structure.AgentStructure;
import com.jizza.engine.api.structure.ConfirmPolicy;
import com.jizza.engine.api.structure.Slot;
import com.jizza.engine.api.structure.SlotWrite;
import com.jizza.engine.api.structure.SlotWriteResult;
import com.jizza.platform.usecase.cato.records.CatoField;
import com.jizza.platform.usecase.cato.records.CatoTable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Cato's Work record as slots (spec 4.4): a work fact said anywhere in chat ("I finished the AWS
 * Solutions Architect today") is saved straight into the record with a "Saved to Cato · Undo" chip
 * (Chiam, 4 Dec 2026). Pay asks first, on a form.
 */
@Component
public class CatoStructure implements AgentStructure {

  public static final String AGENT_KEY = "professional";

  private static final Map<CatoTable, String> DESCRIPTIONS = new LinkedHashMap<>();
  static {
    DESCRIPTIONS.put(CatoTable.PROFILE, "The user's own work profile: headline, summary, where they live, "
        + "links (LinkedIn, GitHub), languages they speak, roles and places they want, work mode, notice "
        + "period. E.g. 'My notice period is 60 days'.");
    DESCRIPTIONS.put(CatoTable.POSITION, "A job the user has or had: employer, title, start and end month. "
        + "A promotion is a new title at the same employer with its start month. E.g. 'I moved to Zoho as "
        + "Senior Software Engineer from 1 Dec'. Leave endMonth out for the current job.");
    DESCRIPTIONS.put(CatoTable.COMPENSATION, "The user's pay: CTC, base, bonus, stock or a hike, as an amount "
        + "in rupees (24 LPA = 2400000). E.g. 'My CTC is 24 LPA'.");
    DESCRIPTIONS.put(CatoTable.EDUCATION, "A degree or course of study: institute, degree, field, years. "
        + "E.g. 'I did my B.E. in CS at PSG Tech, 2014 to 2018'.");
    DESCRIPTIONS.put(CatoTable.SKILL, "One work skill the user has, with level when they said how well "
        + "(learning, working, strong, expert; 'well' = strong). One fact per skill. E.g. 'I know Kotlin well'.");
    DESCRIPTIONS.put(CatoTable.CERTIFICATION, "A professional certification: name, issuer, issued and expiry "
        + "dates; validYears when they said how long it is valid. E.g. 'I passed the CKA today, valid 3 years'.");
    DESCRIPTIONS.put(CatoTable.PROJECT, "A project the user worked on: name, their role, dates, what it was, the "
        + "outcome, skills and tools used. E.g. 'I led the payments revamp at Zoho in 2024 with Kotlin and Kafka'.");
    DESCRIPTIONS.put(CatoTable.ACHIEVEMENT, "A work win worth remembering for an appraisal: what they did, when, "
        + "the result in numbers, who praised it. E.g. 'Today I cut our build time from 20 to 8 minutes'.");
    DESCRIPTIONS.put(CatoTable.GOAL, "A career goal: title, kind (role, skill, learning, network, other), target "
        + "date, skills it needs, status (met when they reached it). E.g. 'I want to be a staff engineer by Dec 2027'.");
    DESCRIPTIONS.put(CatoTable.LEARNING, "A course, book or talk they plan, are doing or finished: title, provider, "
        + "status (planned, doing, done), progress. E.g. 'I started the Kubernetes course on Udemy'.");
    DESCRIPTIONS.put(CatoTable.REVIEW, "An appraisal, 1:1 or feedback: kind (appraisal, one_on_one, feedback_received, "
        + "feedback_given), date, with whom, rating as given, strengths, what to work on. E.g. 'My manager said my "
        + "design docs are excellent'.");
    DESCRIPTIONS.put(CatoTable.CONTACT, "A work contact: name, company, role, relation (manager, peer, report, mentor, "
        + "recruiter, client, other), how they met. E.g. 'Meera is a recruiter at Freshworks'.");
    DESCRIPTIONS.put(CatoTable.APPLICATION, "A job the user applied for or is considering: company, role, how they "
        + "applied (referral, portal, recruiter, direct), stage (saved, applied, screening, interviewing, offer, "
        + "accepted, rejected, withdrawn), referrerName when someone referred them. E.g. 'Applied to Freshworks for "
        + "SDE-3 via referral from Arun'.");
    DESCRIPTIONS.put(CatoTable.APPLICATION_EVENT, "An interview round or update on an application, named by its "
        + "company (and role): date, round, interviewer, mode, outcome. E.g. 'I have the system design round at "
        + "Freshworks on Monday'.");
    DESCRIPTIONS.put(CatoTable.CONTACT_TOUCH, "A time the user was in touch with a work contact, named by contactName "
        + "(and company): date, how (meeting, call, message, email), a short note. E.g. 'Had coffee with Arun "
        + "today, he is moving to Bengaluru'.");
    DESCRIPTIONS.put(CatoTable.MEETING, "A work meeting the user had or has: title, onDate (or startsAt), who was "
        + "there (with: names), agenda, notes, decisions, action items the user owns. E.g. 'In today's 1:1 with "
        + "Priya we decided I move to the platform team; I need to send the RFC by Friday'.");
  }

  private final ObjectProvider<CatoWriter> writer;
  private final boolean enabled;
  private final List<Slot> slots;

  public CatoStructure(ObjectProvider<CatoWriter> writer,
                       @Value("${jizza.professional.enabled:false}") boolean enabled) {
    this.writer = writer;
    this.enabled = enabled;
    List<Slot> out = new ArrayList<>();
    DESCRIPTIONS.forEach((t, description) -> out.add(new Slot(AGENT_KEY + "." + CatoWriter.slotName(t), t.label,
        description + " Only about the user themself.", fields(t),
        t == CatoTable.COMPENSATION ? ConfirmPolicy.ASK : ConfirmPolicy.AUTO,
        t == CatoTable.COMPENSATION ? DataClassification.FINANCIAL : DataClassification.NONE,
        "/career?view=" + view(t))));
    this.slots = List.copyOf(out);
  }

  /** The Work page view that shows a table. */
  public static String view(CatoTable t) {
    return switch (t) {
      case PROFILE, COMPENSATION -> "profile";
      case POSITION -> "experience";
      case EDUCATION -> "education";
      case SKILL -> "skills";
      case CERTIFICATION -> "certifications";
      case PROJECT, ACHIEVEMENT -> "projects";
      case GOAL, GOAL_MILESTONE, GOAL_CHECKIN, LEARNING -> "goals";
      case REVIEW -> "reviews";
      case CONTACT, CONTACT_TOUCH -> "people";
      case APPLICATION, APPLICATION_EVENT -> "jobs";
      case CV_VERSION -> "cv";
      case DOCUMENT -> "documents";
      case MEETING -> "meetings";
    };
  }

  private static List<Slot.Field> fields(CatoTable t) {
    List<Slot.Field> out = new ArrayList<>();
    for (CatoField f : t.fields.values()) {
      if (f.type() == CatoField.Type.REF) continue;
      out.add(new Slot.Field(f.name(), f.hint(), f.required() && !(t == CatoTable.MEETING && f.name().equals("startsAt"))));
    }
    if (t == CatoTable.CERTIFICATION) out.add(Slot.Field.of("validYears", "whole number of years"));
    if (t == CatoTable.APPLICATION) out.add(Slot.Field.of("referrerName", "the person who referred them"));
    if (t == CatoTable.APPLICATION_EVENT || t == CatoTable.COMPENSATION) {
      out.add(Slot.Field.of("company", t == CatoTable.COMPENSATION ? "for an offer: the company offering" : "the application's company"));
    }
    if (t == CatoTable.APPLICATION_EVENT) out.add(Slot.Field.of("role", "the application's role, when they have two at one company"));
    if (t == CatoTable.CONTACT_TOUCH) {
      out.add(Slot.Field.of("contactName", "the person's name"));
      out.add(Slot.Field.of("company", "the person's company, when said"));
    }
    if (t == CatoTable.MEETING) {
      out.add(Slot.Field.of("onDate", "the meeting's day, YYYY-MM-DD"));
      out.add(Slot.Field.of("with", "list of the names of who was there"));
      out.add(Slot.Field.of("actionItems", "list of things the user has to do after it"));
    }
    return out;
  }

  @Override public String agentKey() { return AGENT_KEY; }
  @Override public String agentName() { return "Cato"; }
  @Override public boolean enabled() { return enabled; }

  @Override
  public String routingHint() {
    return "Work and career (jobs, promotions, skills, certifications, projects and wins at work, career "
        + "goals and learning, appraisals and feedback, CV, job applications and interviews, work contacts "
        + "and meetings) are the professional specialist's.";
  }

  @Override public List<Slot> slots() { return slots; }

  @Override
  public SlotWriteResult write(UUID userId, SlotWrite write, Actor actor) {
    // A fact about someone else (a colleague's new job) is not the user's Work record.
    JsonNode about = write.values().get("_about");
    if (about != null && about.isArray() && !about.isEmpty()) return SlotWriteResult.rejected("Not about the user");
    String name = write.slotId().substring(write.slotId().indexOf('.') + 1);
    Optional<CatoTable> t = CatoWriter.bySlotName(name);
    if (t.isEmpty()) return SlotWriteResult.rejected("Cato keeps no " + name);
    String sourceRef = write.sourceMessageId() == null ? null : "message:" + write.sourceMessageId();
    return writer.getObject().save(userId, t.get(), write.values(), sourceRef, write.force());
  }

  @Override
  public void undo(UUID userId, String recordRef, JsonNode before, Actor actor) {
    writer.getObject().undo(userId, recordRef, before);
  }

  @Override
  public Optional<String> describe(UUID userId, String recordRef) {
    return writer.getObject().describe(userId, recordRef);
  }
}
