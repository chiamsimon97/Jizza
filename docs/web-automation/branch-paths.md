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

## Wire kinds and async sub wires

Agreed on the sample https://claude.ai/artifact/6bLQ2xCqeafWQ32d9cLkqT.

| Wire | Edge | Look in the builder | Who waits |
|---|---|---|---|
| Main | plain (and yes/no, cases…) | solid, heavy | each step waits for the one before |
| Sync sub wire | `path:<id>` (side path) | amber, dashed, ⏸ at the port, return arrow | the step that fired it |
| Async sub wire | `async:<id>` | violet, dotted, ↯ at the port, open end | nobody |
| Choice | `choice:<name>` | teal, solid | it is the main thread |

Marks move along a wire only when its step, the wire or its path is picked.

Async sub wires (`config.asyncPaths: [{id, choice?, label?}]`) may leave any step but Start and
End. When the step finishes they start their sub thread; with a `choice`, only when the step chose
it. The sub thread is a straight line with no way out of its last step, nothing else leads into it,
it has no paths of its own and no browser steps (the main line keeps the run's browser). Its steps
run like any step (HTTP, connector, MCP, agent and script steps on their own threads); nothing on the
main line waits for them, but the run is done only when they are. A failing sub-thread step is
marked failed, the rest of its sub thread is skipped, an INFO notification says so, and the run
carries on (`SagaWorkflowEngine.subThreadFailed`).
