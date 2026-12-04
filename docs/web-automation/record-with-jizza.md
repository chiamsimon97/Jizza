# Record with Jizza

Status: built on 2026-12-04, behind `jizza.webauto.record-with-jizza.enabled`
(`JIZZA_RECORD_WITH_JIZZA_ENABLED`, off by default). It needs Jizza Browser Agent 0.43.0.
The approved design is the prototype at https://claude.ai/artifact/ANqZe8p9pYYDsvXUHxjiNA,
which also has the research and the technical plan.

The person does a task once in Chrome. The browser records the usual steps plus a video of the
tab and a picture before each step. Once the person chooses to send them, Jizza asks the AI
**once** to suggest workflows. Each suggestion is reviewed step by step, and approving it saves an
ordinary recorded workflow. Replay stays deterministic, and no model is involved in a run.

## The flow

1. **Start.** Start from Recordings › Record with Jizza, or from the side panel's home
   (`browser.recording.requested`). The server sends `browser.record@1` with
   `jizza: {video, maxMinutes, maxBytes}`. The side panel then shows a consent card. Chrome
   doesn't count a side-panel click for direct tab capture, so the extension falls back to
   Chrome's own sharing picker (tabs first) in an offscreen document, and the person picks the
   tab. "A window or the screen" uses the same picker.
2. **Record.** The browser records steps as usual, and each step carries `meta.videoMs`. Pause
   stops steps and video together. Sensitive fields are blurred, and the video holds while one
   has focus. "Hide part of the page" blurs a box.
3. **Before sending.** The browser keeps the video and pictures and shows them to the person, who
   can cut parts of the video. Then the person chooses one of these:
   - **Send to Jizza:** the segments and pictures are uploaded with `PUT /agent/v1/files`, then
     `browser.recording.media` is sent.
   - **Send steps only:** no video is sent.
   - **Discard:** the recording is thrown away.
4. **Suggest.** `RecordWithJizzaService` checks that every file belongs to the recording's own
   command and browser. It then sends the step log and up to 60 pictures per 30 steps to the
   configured tier, with one retry if the answer can't be read. `JizzaSuggestions` turns the
   answer into draft steps:
   - **Recorded steps are copied.** A suggested step names recorded step numbers, and Jizza copies
     that recorded step, element and all. The model never writes a selector. It may only rename a
     step, explain it, and turn typed values into run inputs. Sensitive values are never shown to
     it (`[hidden]`) and never become inputs.
   - **Only checks and waits can be added.** The model may add `browser.assert@1` and
     `browser.wait@1`, checked field by field. Their element is copied from a recorded step. If
     the element was seen only in the video, the step gets `needsPick` and must be picked on the
     page.
   - **Loops need a recorded list.** A loop is allowed only over a list a recorded step already
     holds.
   - **Everything else is "Not mapped".** It becomes a turned-off placeholder that must be left
     out (or kept as a note) before saving.

   Each suggestion becomes a draft in review (`source = jizza-suggestion`) in the browser that
   recorded it. The frozen proposal is kept, sealed, in `web_recording_suggestions`.
5. **Walkthrough.** The page is `/recordings/jizza/:id?s=<suggestion>`. Each step shows its
   picture (before or after) or 3 seconds of video, what it does, its target and the ways Jizza
   finds it, its inputs and why it was suggested. The person can:
   - Accept or rename it.
   - Pick on page, or Try in Chrome (the existing pick and test-step commands).
   - Merge it with the next step, only where one action does both.
   - Move it, or delete it.
   - Open the full editor (the usual review) for inputs, saved logins, notes and conditions.
6. **Approve.** `save` refuses a suggested draft while any step is unreviewed, Not mapped or
   unpicked. It then compiles the steps like any recording and writes `webauto.jizza.approved` to
   Activity: counts plus a per-step diff, with no typed values. `webauto.jizza.suggested` already
   recorded the model, cost and a hash of each proposal.

## Data and privacy

- **Tables (V111):**
  - `web_recording_media`: status, timeline, the hidden and cut ranges, the analysis, cost and
    keep-until date.
  - `web_recording_suggestions`.
  - `web_recordings.source`.
- **Files:** the bytes stay in `device_files`, envelope-encrypted like every device upload. The
  media rows only point at them.
- **Deletion:** the video and before-pictures are deleted when the last suggestion is approved or
  dismissed, when the recording is discarded, or after 7 days (the sweeper). The after-pictures
  are the steps' own previews and stay with them.
- **Export:** `webRecordings` lists the recordings, suggestions and proposed steps, without bytes.
- **Account delete:** removes these files, and now also every other `device_files` blob of the
  person's devices, which used to stay behind.
- **Credential guard:** the model client still refuses requests with credential-like text.
  Pictures travel as image blocks (`Msg.Image`), so their bytes are not text the guard reads.
- **Cost:** the purpose is `webauto:record-with-jizza`. The daily budget is checked before each
  call, and one recording may spend at most `cost-cap` (1.5 units).

## Limits

| Setting | Default |
|---|---|
| `max-minutes` | 15 (1–30) |
| `max-bytes` | 150 MB |
| `retention` | P7D |
| `tier` | STANDARD |
| `cost-cap` | 1.5 |
| Segments / pictures per recording | 400 / 1000 |
| Suggestions per recording | 5 |
| Steps per call | 30 |
| Pictures per call | 60 |

## Known limits

- A recording longer than 30 steps is asked about in windows of 30, with no merge call. A task
  that crosses a window boundary comes back as two suggestions; the person can approve one and
  dismiss the other.
- A loop's inner steps keep the elements recorded on the first row. Try them in Chrome before
  approving, and pick again where a step should use the row the loop is on.
- There's no voice narration. Typed notes reach the AI instead.
