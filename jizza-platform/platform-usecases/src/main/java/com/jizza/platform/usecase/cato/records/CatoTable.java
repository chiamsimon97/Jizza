package com.jizza.platform.usecase.cato.records;

import static com.jizza.platform.usecase.cato.records.CatoField.integer;
import static com.jizza.platform.usecase.cato.records.CatoField.list;
import static com.jizza.platform.usecase.cato.records.CatoField.of;
import static com.jizza.platform.usecase.cato.records.CatoField.oneOf;
import static com.jizza.platform.usecase.cato.records.CatoField.text;

import com.jizza.platform.usecase.cato.records.CatoField.Type;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Cato's Work record (spec 4.3): each table, the path the screens use for it, and the fields a form
 * may set. The same definitions check the Work page's forms, Cato's chat forms and facts from chat.
 */
public enum CatoTable {

  PROFILE("cato_profile", "profile", "Profile", "Profile", true, List.of(
      text("headline", "Headline", 160), text("summary", "Summary", 4000), text("location", "Location", 120),
      list("links", "Links", 10), list("languages", "Languages", 20), list("rolesWanted", "Roles wanted", 10),
      list("locationsWanted", "Places you'd work", 10),
      oneOf("workMode", "Work mode", "office", "hybrid", "remote", "any"),
      integer("noticePeriodDays", "Notice period (days)", 365))),

  POSITION("cato_position", "positions", "Experience", "Job", false, List.of(
      text("employer", "Employer", 160).need(), text("title", "Title", 160).need(),
      oneOf("employmentType", "Type", "full_time", "part_time", "contract", "internship", "freelance", "other"),
      text("location", "Location", 120), oneOf("workMode", "Work mode", "office", "hybrid", "remote"),
      of("startMonth", "Started", Type.MONTH), of("endMonth", "Ended", Type.MONTH),
      text("team", "Team", 160), text("managerName", "Manager", 120), text("summary", "What the job is", 4000),
      list("bullets", "What you did", 30), list("skills", "Skills used", 40),
      of("parentPositionId", "Follows", Type.REF))),

  COMPENSATION("cato_compensation", "compensation", "Pay", "Pay", false, List.of(
      of("positionId", "Job", Type.REF), of("applicationId", "Application (for an offer)", Type.REF),
      oneOf("kind", "Kind", "ctc", "base", "bonus", "stock", "hike", "offer", "other"),
      of("amount", "Amount", Type.MONEY).need(), text("currency", "Currency", 3),
      of("effectiveFrom", "From", Type.DATE), text("note", "Note", 300))),

  EDUCATION("cato_education", "education", "Education", "Education", false, List.of(
      text("institute", "Institute", 200).need(), text("degree", "Degree", 160), text("field", "Field", 160),
      integer("startYear", "Started (year)", 2200), integer("endYear", "Finished (year)", 2200),
      text("gradeText", "Grade", 60))),

  SKILL("cato_skill", "skills", "Skills", "Skill", false, List.of(
      text("name", "Skill", 80).need(),
      oneOf("skillGroup", "Group", "language", "framework", "tool", "platform", "domain", "soft", "other"),
      oneOf("level", "Level", "learning", "working", "strong", "expert"), of("top", "Top skill", Type.BOOL),
      of("lastUsedMonth", "Last used", Type.MONTH), text("note", "Note", 300))),

  CERTIFICATION("cato_certification", "certifications", "Certifications", "Certification", false, List.of(
      text("name", "Certification", 200).need(), text("issuer", "Issuer", 160),
      text("credentialId", "Credential id", 120), of("url", "Link", Type.URL),
      of("issuedOn", "Issued", Type.DATE), of("expiresOn", "Expires", Type.DATE),
      oneOf("status", "Status", "active", "in_progress", "expired", "lapsed"), list("skills", "Skills", 20))),

  PROJECT("cato_project", "projects", "Projects", "Project", false, List.of(
      text("name", "Project", 200).need(), text("role", "Your role", 160), of("positionId", "Job", Type.REF),
      of("personal", "Personal project", Type.BOOL), of("startMonth", "Started", Type.MONTH),
      of("endMonth", "Ended", Type.MONTH), text("description", "What it is", 4000), text("outcome", "Outcome", 2000),
      list("links", "Links", 10), list("skills", "Skills and tools", 40))),

  ACHIEVEMENT("cato_achievement", "achievements", "Achievements", "Achievement", false, List.of(
      text("title", "What you did", 300).need(), of("onDate", "When", Type.DATE), text("detail", "Detail", 4000),
      text("metricText", "Result in numbers", 300), text("fromWhom", "Praise from", 160),
      of("positionId", "Job", Type.REF), of("projectId", "Project", Type.REF))),

  GOAL("cato_goal", "goals", "Goals", "Goal", false, List.of(
      text("title", "Goal", 300).need(), oneOf("kind", "Kind", "role", "skill", "learning", "network", "other"),
      of("targetDate", "By", Type.DATE), oneOf("status", "Status", "active", "met", "dropped"),
      text("why", "Why it matters", 2000), list("skills", "Skills it needs", 20),
      oneOf("targetLevel", "Level needed", "working", "strong", "expert"))),

  GOAL_MILESTONE("cato_goal_milestone", "goal-milestones", "Milestones", "Milestone", false, List.of(
      of("goalId", "Goal", Type.REF).need(), text("title", "Milestone", 300).need(), of("dueOn", "Due", Type.DATE),
      of("doneOn", "Done on", Type.DATE))),

  GOAL_CHECKIN("cato_goal_checkin", "goal-checkins", "Check-ins", "Check-in", false, List.of(
      of("goalId", "Goal", Type.REF).need(), of("onDate", "On", Type.DATE), text("note", "How it is going", 2000),
      integer("progressPct", "Progress (%)", 100))),

  LEARNING("cato_learning_item", "learning", "Learning", "Learning item", false, List.of(
      text("title", "Title", 300).need(), oneOf("kind", "Kind", "course", "book", "talk", "other"),
      text("provider", "From", 160), of("url", "Link", Type.URL),
      oneOf("status", "Status", "planned", "doing", "done", "dropped"), integer("progressPct", "Progress (%)", 100),
      of("startedOn", "Started", Type.DATE), of("finishedOn", "Finished", Type.DATE), of("goalId", "For goal", Type.REF),
      list("skills", "Skills", 20), text("costNote", "Cost (a note)", 200))),

  REVIEW("cato_review", "reviews", "Reviews and feedback", "Review", false, List.of(
      oneOf("kind", "Kind", "appraisal", "one_on_one", "feedback_received", "feedback_given"),
      of("onDate", "On", Type.DATE), of("periodFrom", "Period from", Type.DATE), of("periodTo", "Period to", Type.DATE),
      text("personName", "With", 160), text("ratingText", "Rating (as given)", 160), text("strengths", "Strengths", 4000),
      text("toImprove", "To work on", 4000), text("notes", "Notes", 4000), list("goalsAgreed", "Goals agreed", 20))),

  CONTACT("cato_contact", "contacts", "People", "Contact", false, List.of(
      text("name", "Name", 160).need(), text("company", "Company", 160), text("role", "Role", 160),
      oneOf("relation", "Relation", "manager", "peer", "report", "mentor", "recruiter", "client", "referrer", "other"),
      text("email", "Email", 200), text("phone", "Phone", 30), of("linkedinUrl", "LinkedIn", Type.URL),
      text("howMet", "How you met", 300), integer("cadenceDays", "Keep in touch every (days)", 730),
      of("lastContactOn", "Last in touch", Type.DATE), text("notes", "Notes", 4000))),

  APPLICATION("cato_application", "applications", "Job search", "Application", false, List.of(
      text("company", "Company", 160).need(), text("role", "Role", 160).need(), of("url", "Job link", Type.URL),
      oneOf("channel", "How you applied", "referral", "portal", "recruiter", "direct", "other"),
      oneOf("stage", "Stage", "saved", "applied", "screening", "interviewing", "offer", "accepted", "rejected", "withdrawn"),
      of("appliedOn", "Applied on", Type.DATE), of("nextActionOn", "Next step on", Type.DATE),
      text("nextAction", "Next step", 300), of("cvVersionId", "CV sent", Type.REF),
      of("referrerContactId", "Referred by", Type.REF), text("description", "Job description", 20000),
      text("notes", "Notes", 4000), text("closedReason", "Why it closed", 300))),

  APPLICATION_EVENT("cato_application_event", "application-events", "Rounds and updates", "Update", false, List.of(
      of("applicationId", "Application", Type.REF).need(), of("onDate", "On", Type.DATE),
      oneOf("kind", "Kind", "stage_change", "interview", "follow_up", "note"),
      oneOf("stage", "New stage", "saved", "applied", "screening", "interviewing", "offer", "accepted", "rejected", "withdrawn"),
      text("roundName", "Round", 120), text("interviewer", "Interviewer", 160),
      oneOf("mode", "Mode", "onsite", "video", "phone", "other"), text("prepNotes", "Prep notes", 4000),
      text("outcome", "Outcome", 300))),

  CV_VERSION("cato_cv_version", "cv-versions", "CVs", "CV", false, List.of(
      text("name", "Name", 160).need(), text("target", "For (role or company)", 200),
      text("description", "Job description", 20000))),

  DOCUMENT("cato_document", "documents", "Documents", "Document", false, List.of(
      text("title", "Title", 200).need(),
      oneOf("kind", "Kind", "cv", "offer_letter", "relieving_letter", "experience_letter", "certificate", "appraisal_letter", "other"),
      of("onDate", "Dated", Type.DATE), of("applicationId", "Application", Type.REF), of("positionId", "Job", Type.REF),
      of("certificationId", "Certification", Type.REF), text("notes", "Notes", 2000))),

  CONTACT_TOUCH("cato_contact_touch", "contact-touches", "Times in touch", "Touch", false, List.of(
      of("contactId", "Person", Type.REF).need(), of("onDate", "On", Type.DATE),
      oneOf("kind", "How", "meeting", "call", "message", "email", "other"), text("note", "Note", 2000))),

  MEETING("cato_meeting", "meetings", "Meetings", "Meeting", false, List.of(
      text("title", "Meeting", 300).need(), of("startsAt", "Starts", Type.DATETIME).need(),
      of("endsAt", "Ends", Type.DATETIME), text("agenda", "Agenda", 4000), text("notes", "Notes", 20000),
      list("decisions", "Decisions", 30), of("projectId", "Project", Type.REF)));

  public final String table;
  /** The path segment under /api/cato. */
  public final String path;
  public final String label;
  /** One row's name: "Job", "Skill". */
  public final String noun;
  /** One row per account (the profile). */
  public final boolean single;
  public final Map<String, CatoField> fields;

  CatoTable(String table, String path, String label, String noun, boolean single, List<CatoField> fields) {
    this.table = table;
    this.path = path;
    this.label = label;
    this.noun = noun;
    this.single = single;
    Map<String, CatoField> map = new LinkedHashMap<>();
    fields.forEach(f -> map.put(f.name(), f));
    this.fields = java.util.Collections.unmodifiableMap(map);
  }

  public static Optional<CatoTable> byPath(String path) {
    return Arrays.stream(values()).filter(t -> t.path.equals(path)).findFirst();
  }

  public static Optional<CatoTable> byTable(String table) {
    return Arrays.stream(values()).filter(t -> t.table.equals(table)).findFirst();
  }
}
