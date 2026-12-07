# Step settings panel redesign: implementation plan

Approved design: https://claude.ai/artifact/K5QLKyZ7vniSfVY5xzKURT (Chiam, 2026-12-07 IST).
Presentation and wording only. No config key is renamed or reshaped, no executor or engine code changes.

## The shell

New folder `jizza-client/src/components/workflow/stepPanel/`:

| File | What it holds |
|------|---------------|
| `sections.ts` | The section order (What to do → More), each section's title, caption, colour and icon. |
| `PanelSection.tsx` | One section card: icon tile, title, caption, folded summary pill, "Needs attention" badge, chevron. Folded content stays mounted (class `hidden`, the MoreOptions lesson). CSS `order` keeps the anatomy order even when sections come from different components. |
| `StepHeader.tsx` | Category tile and label, editable name, risk badge, Set up with Jizza, close, the live summary sentence. |
| `RunsOn.tsx` | The dark "Runs on" card with its status line and the chooser (browser, device, account, server, agent). |
| `categories.ts` | Step category (Start, Web automation, Apps & services, AI, Logic, Data, People, Devices, Reuse) from the node type and `preset`. |
| `risk.ts` | Risk badge from ActionType: catalog `actionType` for device and web steps, the tool's for service actions and MCP tools, the method for HTTP requests; "Guardrails decide" for agents and jobs; "As its workflow does" for modules and Repeat for each item. |
| `summary.ts` | The summary sentence per step type and web action, and the one-line summaries of folded sections (timing, failure, more). Pure functions, unit tested. |
| `controls.tsx` | Shared controls: `DurationField` (amount + unit, converts to the key's unit: ms, s or ISO), `ChoiceField` (segmented when 2–4 short options, else a select), `SwitchField`. |
| `CommonSections.tsx` | Sections every step that does work shares: Timing & reliability (`retry.maxAttempts`, `retry.backoffMillis`), If it fails (`onFailure`, `ifNoAnswer`), Paths out (wraps `PathsSection`), More (allow going back, note, step ID with Copy). Each takes `extra` content for step-specific fields. |
| `GivesBack.tsx` | Gives back table: value, kind, sample (from the last test or run). |

`CanvasInspector` keeps its props, save, dirty check, Configure using Jizza and the locked-group notice. Its body becomes: header → banner (test result or past run) → Runs on → the step's sections → footer (status in words, Test step where the step can be tested, Close, Save).

## Moving each step onto the shell

One step type (or one family of web actions) per commit, tests updated in the same commit:

1. Shell, header, footer, Note and step ID into More. Every step gets the header and footer.
2. Web steps (`WebStepFields`): Browser → Runs on; Step dropdown → "Change step type" in More; element → Target with Technical locator (Edit selectors); action fields → What to do, with labels for every input key (no labels made from keys); timeout, tries, real mouse, highlight → Timing; When it still fails, If I don't answer, screenshot → If it fails; side paths, outcome paths, Branch by button → Paths out; approval-card notes → More; Test step → footer, its result → banner.
3. Fill several fields and Fill a whole form (`FillFormFields`, `LayerFields`): rows unchanged inside What to do; Send button and Read the site's errors → Target.
4. Service action, MCP tool, HTTP request, Work a job: account or server → Runs on; arguments stay where they are (JSON kept); HTTP sign in, fields, headers, response grouped into What to do, Inputs and Gives back; Fail on an error status → If it fails.
5. Ask an agent, Work out a value, Set variables, Remember between runs, Run a function.
6. Split yes or no, Choose a path, Carry on only if, Run paths at once, Wait for all paths (time limit → Timing, late paths → If it fails), Repeat for each item (items at a time → Timing, keep going → If it fails, new browser session → More), Wait a while, End the run, Run a module.
7. Ask for approval, Ask me, Notify me.
8. Device action (non-web): device → Runs on; fields labelled from the catalog's own words; time limit → Timing.
9. Start: run inputs into Gives back. The trigger stays in the workflow toolbar for this change (moving it needs the trigger APIs inside the panel; noted as a follow-up).
10. Words: verb-first step names in the palette and new steps (`NODE_META`, `WEB_PALETTE`), help guides and Configure using Jizza starters that quote them.

Retries and failure handling show on steps that already have them in the engine (`WorkflowNode.retryOrDefault`, `SagaWorkflowEngine.handleExhausted`): service action, MCP tool, HTTP request, agent, notify, job, device and web steps. Steps whose failures are permanent (formulas, conditions, scripts) get If it fails without tries.

## Tests

- Keep `CanvasInspector.test.tsx`, `PathsSection.test.tsx`, `MoreOptions.test.tsx`, `GoBackFields.test.tsx`, `configureWithJizza.test.tsx` and the other workflow tests green; update the queries whose labels change.
- New: `summary.test.ts` (summary sentence per type and web action, folded-section summaries), `risk.test.ts`, `controls.test.tsx` (duration conversion keeps the key's unit), `PanelSection.test.tsx` (folded content stays mounted, attention opens it).
- Check the builder in a browser after each group against the design, then `npm run build`.
