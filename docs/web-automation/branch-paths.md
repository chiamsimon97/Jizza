# Branch paths on browser steps

Approved design: https://claude.ai/artifact/6FESSr2Vb1vb47Gy2DvZky

Any browser step, and any field, column or choice inside it, can have its own path. Which path
runs is decided by what the page did, never by AI.

| | Side path (returns) | Choice path (goes on) |
|---|---|---|
| On | The whole step, or one field: a `fillRows` column key, a `fillForm` field index, a `fillLayer` field id | One choice of `clickOneOf`, `selectOption`, `selectRadio`, `chooseOption` |
| Runs when | A popup shows after the field is set (`on: "popup"`, optionally only for `value`), or always when the field gets `value` (`on: "always"`) | The step's output says it chose that option (`clicked`, `selected`, `selected.value`, `chosen`) |
| Then | Back to the step: next field, next row | Its own steps; recorded ones rejoin where the step's usual way out goes |
| Steps | Browser steps only, run by the extension inside the step's own command | Any |
| Stored | `config.paths[]` + edge `branch: "path:<id>"` to the first step; a straight line ending with no way out | `config.choicePaths[]` + edge `branch: "choice:<name>"` |

## Engine

- `PathSteps` (engine-api): reading paths, chains, what a choice step chose.
- `WorkflowValidator.checkPaths`: side paths are straight lines of browser steps, nothing else
  leads into them, no nested paths, last step has no way out; every `path:`/`choice:` edge names one
  the step has, once.
- `SidePaths` (engine-workflow): at dispatch, each side path's steps (inputs rendered for the run)
  go into the command as `paths: [{id, field, value, on, waitMs, label, steps: [{key, action,
  version, input}]}]`. The output lists each time a path ran: `paths: [{id, row, field, steps:
  {<nodeId>: output}}]`, plus `unhandledPopups`.
- `SagaWorkflowEngine.finishNode`: side-path steps are settled from the output (DONE with their
  last output and `pathRuns`, else SKIPPED); a choice step takes the edge of the choice it made, or
  its usual way out. A step with side paths is never batched by fast replay (its graph forks).

## Recording

A recorded step on a path carries `meta.path = {parent: <seq>, id?, field?, value?, choice?, on?}`.
`StepCompiler` turns those into the config and edges above, and `RecordingGraph` reads them back
(the parent by its place in the steps). Review edits: `{op: "path", seq, path | null}` and
`{op: "attachRecording", seq, recordingId, path}` (Record a path from the walkthrough). Record with
Jizza keeps a recorded step's path when the AI keeps both it and its parent.
