# Form Builder redesign

Approved design: https://claude.ai/artifact/T7Gc4HvtBubdPoLHo4qLmo (Chiam, 2026-12-07).
Same principles as the step panel redesign (docs/step-panel-redesign-plan.md): one anatomy, plain
verb-first words, technical details folded, status in words. Presentation only: every saved key
(field `type`, `name`, `required`, `choices`, `binding`, `pending`, settings…) and the forms API are unchanged.

## Field panel (`FieldSettings.tsx`)

Header (family + type, question as title, summary sentence) · banner (suggested: Keep / Remove; problem) ·
dark card (Answer goes to / Answer fills) · **Question** · **Answer** · **Rules** · **Gives back** (folded:
"Saved as" = the link name) · **More** (folded: type, ID, Duplicate, Remove) · footer (status in words, Done/Keep).
Sections use the step panel's colours and folding (`stepPanel/sections.ts`, `MoreOptions.useFold`) via
`panelParts.tsx`. Words come from pure functions in `summary.ts` (unit tested).

## Form panel (`FormSettingsPanel`)

About this form · After sending · Starts workflows (linked ones with switches, a picker for another, same
`setWorkflows` call) · More (form ID, Take the form offline). Unpublish left the top bar.

## Palette, cards and top bar

Tabs Fields / From a workflow; seven purpose groups with plain names (`FIELD_GROUPS`, `FIELD_SPECS`). Cards show
type + one fact (`cardFact`); Accept → Keep. Top bar: status in words, "N fields need attention" jumps to the
first, Publish / Publish changes, Submissions → Responses.
