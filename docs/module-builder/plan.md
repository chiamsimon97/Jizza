# Module Builder plan (M4)

Source of truth for wording and decisions: the plan doc
https://claude.ai/artifact/6D4dQJizMMUcFf4ueK9CWd (10 Dec 2026). This file is the build summary
that lives with the code. Status: **built (10 Dec 2026)**, see "What was built" at the end.

- Branch: `release/M4_0_0`, cut from `release/M3_0_0` at `f9e23812` (PR #242 merge, 10 Dec 2026).
- Migrations: last on the base is `V122__lent_app_agents.sql`; the Module Builder reserves
  **V123-V126**. Re-check before each PR.
- Server switch: `JIZZA_MODULES_ENABLED` (`jizza.modules.enabled`), off by default.
- Rule kept from Chiam (2026-10-21): pages and actions run on saved, deterministic bindings and
  built-in steps. AI only writes the page definition; it never decides anything at run time.

## What it is

Any agent (Kai, Vita, Cato, or a user-made agent) can own **modules**: sets of **pages** built from
a fixed catalogue of **components**, each bound to the user's own tools through a saved
**binding**, styled with a **theme** and per-component **variants**, and described by **record
types** so Jizza understands the data. Jizza builds most pages from a sentence; the manual builder
edits anything.

## Words

| Word | Meaning |
| --- | --- |
| Module | Named group of pages owned by one agent, with a menu entry and a theme |
| Page | Title, layout grid, page filters, components |
| Component | One unit: list, table, form, chart, stat, button, ... |
| Variant | Named design for a component, picked from a gallery |
| Theme | Accent, density, radius, font scale, chart palette for a module (design tokens only) |
| Data source | MCP tool, API connector tool, workflow, Jizza record type, reach-ladder app, page variable |
| Record type | Typed row description: fields, kinds, units, keys, tags, classification, meaning |
| Binding | Saved mapping: source, inputs, list path, fields picked + ordered, slot mapping, formats, refresh |
| Action | Trigger -> collect -> map -> confirm -> run (tool or workflow) -> after (toast, refresh, navigate, save) |
| Page variable | Value shared by components (selected row, filter, form answers); components never call each other |

## Component catalogue (25)

All data components share: loading/empty/error states, "as of" time, refresh, export CSV.

| Family | Components |
| --- | --- |
| Collections | List, Table, Cards grid, Kanban board, Calendar, Tree |
| Single record | Detail view, Form (Form Builder field types), Key-value strip |
| Numbers and charts | Stat tile, Line/area chart, Bar chart, Donut, Band chart |
| Actions and feedback | Button, Confirmation dialog (setting on any action), Action menu, Alert banner, Toast |
| Layout and text | Section, Tabs, Columns, Text, Empty state / intro, Filter bar |

Helpers per collection: search, filter, group by, sort, paging, multi-select + bulk actions;
table adds column pick/order/resize, subtotals, frozen column, inline edit, totals row.
"Visible when" / "enabled when" use JEXL. Only fields listed in the binding reach the page.

## Binding steps (side panel)

1. Pick a source (READ action type only for display).
2. Fill its inputs (fixed, page filter, page variable, `{{ }}` mapping).
3. Pick the list inside the output.
4. Pick and order fields; rename labels.
5. Map fields to the component's slots (title, subtitle, badge, image, value, date, group, amount).
6. Format and transform (money, percent, date, colour rule, JEXL formula field).
7. Refresh rule and cache time.

Actions: confirmation on by default for anything not READ/DRAFT; guardrails, step-up, approvals and
audit exactly as for workflow steps; MONEY never auto-runs. An action can start any workflow.
When a tool's output shape changes, missing fields show "Out of date" and Jizza offers a fix.

## Record types

Extend the `AgentStructure` slots (engine-api `structure/`). Sources: inferred from an MCP tool's
`outputSchema` (or a saved sample for API tools, which today only have `inputSchema`), built-in
Kai/Vita/Cato slots (read-only), or user-made (rows kept by Jizza in `module_record`). Unlocks a
`query_records` READ tool for agents, chat facts saved with "Saved to ... Undo", joins by semantic
tag, pointer memories. Outside-tool rows are cached per user (encrypted), not owned.

## Tables

| Migration | Tables |
| --- | --- |
| V123 | `record_type`, `record_source_link` |
| V124 | `module`, `module_page`, `module_page_version` |
| V125 | `module_record`, `module_source_cache` |
| V126 | `module_theme`, `module_template` |

## Server and web

- `ModuleUseCase`, `PageDefinitionValidator`, `RecordTypeUseCase`, `ModuleDataUseCase`
  (`POST /api/modules/{id}/pages/{slug}/data`), `ModuleActionUseCase`
  (`POST .../actions/{actionId}`), `ModuleBuilderTools` (AI: add_component, bind_source,
  map_fields, add_action, set_theme, preview_page), `RecordQueryTool`.
- APIs: `/api/modules`, `/api/modules/{id}/pages`, `/api/record-types`, `/api/record-types/infer`.
- Web: `jizza-client/src/modules/` renderer registry (kind -> component, variants, panel, sample
  data); builder `/agents/{id}/modules/{moduleId}/edit` laid out like the Form Builder with the
  #239 step-panel anatomy; live pages `/m/{moduleSlug}/{pageSlug}`, listed in the agent's area.
- Pages run with the viewer's own connections (or org-lent apps, #242). No user code, HTML or CSS.

## Reuse

Form Builder (#94, #240), step panel shell `InSection` (#239), workflow engine + `{{ }}` + JEXL,
MCP tools with `outputSchema`/`actionType`, guardrails, reach ladder (V120-V122), AgentStructure +
structure_write + learner, Kai components (DataTable, Sparkline, StackedBar, ScoreRing,
StatusBadge, OrderDialog), Vita components (RedFlagBanner, Readings, DoseSlotCard),
`components/charts`, intro slides (#230), org locks (#242). Kai/Vita/Cato screens stay as they are
in M4 and gain "Add a page".

## Phases (one PR each into release/M4_0_0)

0. Groundwork + design canvas (builder, gallery, 3 sample pages). Gate: Chiam approves.
1. Record types (V123), inference, built-in types, `query_records`.
2. Pages + renderer (V124): List, Table, Cards, Detail, Stat, Text, Section, Tabs, Columns,
   Filter bar; data endpoint + cache; pages in the agent area.
3. Manual builder: palette, canvas, panel, field pick/order, slots, helpers, variants, theme,
   draft/publish.
4. Forms and actions; charts, kanban, calendar, tree.
5. AI builds the page: builder tools, chat preview card (Keep / Change / Open in builder), evals.
6. User-made record types (V125-V126), chat facts into them, templates, org sharing and locks,
   help guides.

## Decisions for Chiam (recommended first)

| # | Decision | Recommended |
| --- | --- | --- |
| D1 | Where pages appear | Inside the agent's area + agent page (not a new menu entry) |
| D2 | Kai/Vita/Cato screens | Keep in M4; templates later (M5) if chosen |
| D3 | Who builds pages with outside-changing actions | Every user, org admins can lock off |
| D4 | Confirmation | Always for non-READ/DRAFT; guardrails may auto-run, never money |
| D5 | Rows Jizza keeps itself | In M4 Phase 6 |
| D6 | Design gate | Canvas approved before screen code |
| D7 | Phone apps | Read-only web view in M4 |
| D8 | Plans | All three (Individual, Family, Organization) |

Open, not blocking: eval pass bar (proposed 0.8); public module templates on Discover.

## Chiam's decisions (10 Dec 2026)

- D1: pages live inside the owning agent's area (the builder gives that agent structure for its data).
- D2: Kai, Vita and Cato screens stay as they are; users can add extra pages inside them.
- D3: users build pages on their own account. Making a page part of an organization, or sharing it
  to the organization, needs approval from the organization's Owner or an Admin (an Owner's or
  Admin's own share is approved at once).
- D4, D6-D8: recommendations (every user may build buttons; buttons that change anything always
  confirm, money never runs on its own and needs a fresh password check; phone gets the web view;
  all plans). D5: Jizza stores rows for data no tool holds ("Lists Jizza keeps").
- The design gate was skipped: Chiam asked to build it straight away.

## What was built

- One migration, `V123__module_builder.sql` (record_type, module_record, module, module_page,
  module_page_version). Next free migration: **V124**.
- Server: `ModuleUseCase` (modules, pages, drafts, publish, versions, restore, org approval),
  `ModuleDataUseCase` (sources: connector READ tools, API read actions, Jizza lists, sample rows;
  per-component data with only the fields the page uses; buttons through the guardrails),
  `RecordRows`, `PageDefinitions` (validation and field projection), `ModuleToolProvider`
  (Jizza tools: records_*, pages_build). API under `/api/modules` and `/api/record-types`.
- Web: `/pages` (Agents > Pages: pages, Lists Jizza keeps, approvals), `/pages/:module/:slug`
  (live page) and `/pages/:module/:slug/edit` (builder: drag-drop canvas with 12-column resize,
  layers, inspector with data/show/look/buttons/more, themes, undo/redo, autosave, Try it mode,
  phone preview, versions). Agent areas (Health, Money, Work, agent overview) show a strip of the
  agent's pages.
- Live pages: click-to-filter charts, filter bars, search/chips/group/sort, table/cards/board views,
  board drag runs the move button, row drawer, followed detail, count-up numbers, alerts, forms,
  confirm dialog showing what will be sent.
- Tests: `ModuleBuilderE2eTest`, `ModuleOrgShareE2eTest`, client `modules/logic.test.ts`,
  `modules/builder/state.test.ts`.
- Turn it on with `JIZZA_MODULES_ENABLED=true` (backend and web rebuild).

## Describe a page and the tool map (10 Dec 2026, after #243)

Chiam: Jizza must build a page from a prompt for the MCP tools the person picks, as a draft they
review and save, and there must be a page showing how each tool is wired to the parts.

- `POST /api/modules/generate` (`PageGenerator`): prompt + chosen tools (none = any). Read tools
  without required inputs are run once to learn their fields (max 5); the model gets the fields,
  2 sample rows, every tool's inputs and the component catalogue (`PageCatalogue`). Its page is
  checked against the person's tools: a tool that changes things never fills a part, unknown tools
  are dropped, buttons to changing tools always confirm. One retry when the answer isn't a valid
  page. Saved as a draft (module built by Jizza, unpublished). With `moduleId` + `slug` it changes
  that page's draft instead (builder's "Change with Jizza"; Undo takes it back).
- `GET /api/modules/tool-uses`: where the person's pages use each tool, list and workflow.
- The chat tool `pages_sources` now gives each tool's description and inputs.
- Web: Describe bar on Pages, "Describe it to Jizza" in Add a page (tool picker by connector,
  Read vs button), build progress and a "how your tools are wired in" result; builder Map mode
  (tools left, parts right, solid lines = fills, dashed = a button sends; hover lights up,
  click shows inputs and which button fills each, fields given back, add a part from a tool);
  Pages > Your tools tab (every connector tool, what it does, where pages use it).
