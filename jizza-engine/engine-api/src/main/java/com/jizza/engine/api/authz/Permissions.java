package com.jizza.engine.api.authz;

/**
 * Names of the permissions defined in {@code security/permissions.json}. Strings rather than an
 * enum, so a new permission is a JSON entry plus a constant. Startup fails if a constant here is
 * missing from the file.
 */
public final class Permissions {

  private Permissions() {}

  public static final String CONNECTOR_VIEW = "connector_view";
  public static final String CONNECTOR_CREATE = "connector_create";
  public static final String CONNECTOR_MODIFY = "connector_modify";
  public static final String CONNECTOR_DELETE = "connector_delete";
  /** Using an organization's connector actions through one's own agents, without seeing setup. */
  public static final String CONNECTOR_USE = "connector_use";

  public static final String AGENT_VIEW = "agent_view";
  public static final String AGENT_CREATE = "agent_create";
  public static final String AGENT_MODIFY = "agent_modify";
  public static final String AGENT_ARCHIVE = "agent_archive";

  public static final String AGENT_TEMPLATE_VIEW = "agent_template_view";
  public static final String AGENT_TEMPLATE_MANAGE = "agent_template_manage";
  public static final String AGENT_TEMPLATE_INSTALL = "agent_template_install";

  public static final String MEMBERS_VIEW = "members_view";
  public static final String MEMBERS_INVITE = "members_invite";
  public static final String MEMBERS_MODIFY = "members_modify";
  public static final String MEMBERS_REMOVE = "members_remove";
  public static final String MEMBERS_TRANSFER_OWNERSHIP = "members_transfer_ownership";

  public static final String GUARDRAILS_VIEW = "guardrails_view";
  public static final String GUARDRAILS_LOCK = "guardrails_lock";

  /** Editing the organization's public profile and asking for, withdrawing or ending a listing. */
  public static final String LISTING_MANAGE = "listing_manage";

  public static final String DEVICE_VIEW = "device_view";
  public static final String DEVICE_PAIR = "device_pair";
  /** Sending work to a device from a workflow step or through an agent. */
  public static final String DEVICE_USE = "device_use";
  /** Enrollment tokens, workspace devices, and other people's devices in the workspace. */
  public static final String DEVICE_MANAGE = "device_manage";

  /** Organization Blueprints (spec 2.5). These are ceilings; positions grant subsets of them. */
  public static final String ORG_TREE_VIEW = "org_tree_view";
  public static final String ORG_TREE_MANAGE = "org_tree_manage";
  public static final String ORG_SEATS_MANAGE = "org_seats_manage";
  public static final String ORG_SETTINGS_MANAGE = "org_settings_manage";
  public static final String ORG_POSITIONS_MANAGE = "org_positions_manage";
  public static final String ORG_TEMPLATES_INSTALL = "org_templates_install";
  public static final String BLUEPRINT_VIEW = "blueprint_view";
  public static final String BLUEPRINT_DESIGN = "blueprint_design";
  public static final String BLUEPRINT_PUBLISH = "blueprint_publish";
  public static final String BLUEPRINT_COMPANY_DESIGN = "blueprint_company_design";
  public static final String JOB_POST = "job_post";
  public static final String JOB_VIEW_SCOPE = "job_view_scope";
  public static final String JOB_MANAGE_SCOPE = "job_manage_scope";
  public static final String ORG_INSIGHTS_VIEW = "org_insights_view";

  /** The fourteen Blueprints permissions: ceilings the account role sets and positions grant within. */
  public static final java.util.List<String> ORG = java.util.List.of(
      ORG_TREE_VIEW, ORG_TREE_MANAGE, ORG_SEATS_MANAGE, ORG_POSITIONS_MANAGE, ORG_SETTINGS_MANAGE,
      ORG_TEMPLATES_INSTALL, BLUEPRINT_VIEW, BLUEPRINT_DESIGN, BLUEPRINT_PUBLISH,
      BLUEPRINT_COMPANY_DESIGN, JOB_POST, JOB_VIEW_SCOPE, JOB_MANAGE_SCOPE, ORG_INSIGHTS_VIEW);

  /** What an Admin holds at scope org without a position (spec 2.5): structure, never jobs. */
  public static final java.util.List<String> ORG_ADMIN_STRUCTURE = java.util.List.of(
      ORG_TREE_VIEW, ORG_TREE_MANAGE, ORG_SEATS_MANAGE, ORG_POSITIONS_MANAGE, ORG_TEMPLATES_INSTALL,
      ORG_SETTINGS_MANAGE, BLUEPRINT_COMPANY_DESIGN);

  public static final java.util.List<String> ALL = java.util.List.of(
      CONNECTOR_VIEW, CONNECTOR_CREATE, CONNECTOR_MODIFY, CONNECTOR_DELETE, CONNECTOR_USE,
      AGENT_VIEW, AGENT_CREATE, AGENT_MODIFY, AGENT_ARCHIVE,
      AGENT_TEMPLATE_VIEW, AGENT_TEMPLATE_MANAGE, AGENT_TEMPLATE_INSTALL,
      MEMBERS_VIEW, MEMBERS_INVITE, MEMBERS_MODIFY, MEMBERS_REMOVE, MEMBERS_TRANSFER_OWNERSHIP,
      GUARDRAILS_VIEW, GUARDRAILS_LOCK,
      LISTING_MANAGE,
      DEVICE_VIEW, DEVICE_PAIR, DEVICE_USE, DEVICE_MANAGE,
      ORG_TREE_VIEW, ORG_TREE_MANAGE, ORG_SEATS_MANAGE, ORG_SETTINGS_MANAGE,
      ORG_POSITIONS_MANAGE, ORG_TEMPLATES_INSTALL, BLUEPRINT_VIEW, BLUEPRINT_DESIGN, BLUEPRINT_PUBLISH,
      BLUEPRINT_COMPANY_DESIGN, JOB_POST, JOB_VIEW_SCOPE, JOB_MANAGE_SCOPE, ORG_INSIGHTS_VIEW);
}
