# Web recorder: gap matrix against Claude and other recorders

Status: **all three phases are built.** Phase 1 (G1–G6) on 2026-12-03 (`jizza-agent-browser`
0.39.0); Phase 2 (G7–G10, G13) on the Jizza side, branch `feature/recorder-phase-2`, against
0.40.0; Phase 3 (G11, G12, and values read before a loop used inside it) on branch
`feature/recorder-phase-3`, with G11 built in the extension (0.41.0) and only a catalog text change
here. The matrix below describes things as they stood **before** Phase 1; sections 5 to 7 say what
changed. Written against `Jizza` `release/M3_0_0` (82d7fbb0) and `jizza-agent-browser` `main` (3653271, 0.38.0).

The goal: a person can record any kind of web application, turn the recording into a workflow, and
run it as often as they like. The rule stays: **replay is deterministic.** Every recorded event
becomes one step the person can see and change, and nothing at run time decides what a step does.

## 1. What the other recorders do

Sources are listed at the end ([S1]…). "Unverified" means no official page confirms it.

**Claude in Chrome, "Record workflow"** (Dec 2025 [S1]). You do the task while Claude watches the
screen; Claude then writes a *shortcut*: a name, a prompt describing what you did, and the start
URL [S2]. Running it means the model reads that prompt and works the page again, so each run may
differ. Shortcuts can be scheduled (daily, weekly, monthly, yearly) and need Chrome open [S3]. Which
events it captures beyond "clicking and typing" is not documented (unverified). Passwords: at run
time Claude can ask 1Password to fill them so it never sees them [S3]. Claude Code's Chrome tools
say JS dialogs block the browser and must be closed by hand [S4].

**Claude Cowork, "Record a skill"** (Mac). Captures the whole screen plus your voice for about 10
minutes, keeps screenshots rather than video, and proposes a skill (model-read instructions) [S5].
No masking of secrets; the guidance is not to type them while recording [S5].

**Chrome DevTools Recorder.** 14 step types: navigate, click, doubleClick, change, keyDown/keyUp,
scroll, hover (added by hand only, as it "pollutes" recordings), setViewport, close,
waitForElement, waitForExpression, emulateNetworkConditions, customStep [S6][S7]. Each step stores
several selectors (ARIA, test-id CSS, id, CSS, XPath, pierce for shadow DOM, text); frames are an
index path; popups are a `target`. "Add assertion" makes a `waitForElement` with count, visibility
and properties. Exports JSON and Puppeteer [S6].

**Playwright codegen.** Records click (button, modifiers, count), hover, fill, press, select,
check/uncheck, setInputFiles, navigate, open/close page. Actions carry signals for popup, download
and dialog (dismissed). Toolbar assertions: visible, text, value, checked, ARIA snapshot. One
locator per step (role, text, test id first), with `frameLocator` for iframes [S8][S9].

**Selenium IDE.** Control flow (if/else, while, times, for each, run another test), store
text/value/attribute/title into variables, waits for present/visible/editable, assert (stop) and
verify (go on), select frame/window, mouse over/out, drag and drop, dialog commands (choose OK or
Cancel on next confirmation, answer on next prompt), several locators per element tried in turn
[S10][S11].

**UI.Vision RPA.** Selenium-style commands, plus `csvRead` row loops, `storeText`, `selectFrame`,
`selectWindow`, `onDownload`, visual and OCR clicks (not recordable), `answerOnNextPrompt`, and
`onError` goto/ignore. It saves one chosen locator per step [S12].

**Power Automate Desktop.** Records clicks and typing on UI elements, with dropdown and date
screens; loops and conditions can't be recorded. Actions include hover, populate text, set
dropdown, "Wait for web page content", "If web page contains", "Extract data from web page" with
a pager, and a per-action "If a pop-up dialog appears" setting. Several selectors per element are
tried in order. Per-action "On error" retries N times every X seconds, then goes on. Sensitive
variables are masked [S13].

**What this means for Jizza.** The two Claude recorders turn a recording into instructions a model
reads on each run. Jizza deliberately does not: our recordings compile to fixed steps, like
DevTools, Playwright, Selenium IDE and PAD. So the useful lessons come from the deterministic
recorders. From Claude we take what fits that rule: notes on steps (the narration idea) and
scheduled runs (Jizza has these already).

## 2. The matrix

Legend:
- **Jizza records**: what the recorder captures by itself (auto), only when the person asks in the
  side panel (manual), or not at all (no).
- **Action**: the workflow action the step becomes.
- **Builder**: whether the builder's Web Automation group can add and edit it.
- **Replay**: whether the extension runs it.
- Others: **CDT** DevTools Recorder, **PW** Playwright codegen, **SIDE** Selenium IDE, **UIV**
  UI.Vision, **PAD** Power Automate Desktop, **CiC** Claude in Chrome. Y = recorded,
  M = added by hand, – = not documented.

### 2.1 Everyday events

| Event | Others | Jizza records | Action | Builder | Replay | Gap |
|---|---|---|---|---|---|---|
| Click, right, middle, modifier click | all Y | auto | `browser.click@2` | Y | Y | none |
| Double click | CDT, PW, SIDE Y | auto (merged within 400 ms) | `click {clickCount:2}` | Y | Y | none |
| Typing into a field | all Y | auto, one step per field on leave | `browser.setText` | Y | Y | none |
| Key by key typing | SIDE, UIV | manual only | `browser.typeInto` | Y | Y | none (choice in builder) |
| Enter in a field | all Y | auto (`pressEnter`) | `setText` | Y | Y | none |
| Shortcut with Ctrl/Alt/Meta | CDT, PW, SIDE Y | auto | `browser.sendKeys` | Y | Y | **G4**: recorded as typed (`Meta+K`); fails on a PC replaying a Mac recording |
| Single keys outside a field (letters, Space, Backspace, Delete, PageDown, Home/End, F-keys) | CDT, PW Y | **no** (only Enter, Esc, Tab, arrows) | `sendKeys` | Y | Y | **G4**: app shortcuts such as Gmail's `j`/`e` are lost |
| Native select | all Y | auto | `browser.selectItem` | Y | Y | none |
| Custom dropdown, combobox, multi-select | PAD Y | auto | `selectOption`, `selectItem`, `chooseOption` (manual) | Y | Y | none |
| Checkbox, radio, switch, toggle | all Y | auto | `setCheckbox`, `selectRadio`, `ensureState`, `answerGrid` | Y | Y | none |
| Steppers and sliders | – | auto | `browser.setNumber` | Y | Y | none |
| Dates and ranges | PAD Y | auto (typed), calendar clicks by mapping | `setDate`, `pickDate`, `pickDateRange`, `pickSlot` | Y | Y | none |
| Rich text, tags | SIDE `editContent` | auto | `setRichText`, `addTags` | Y | Y | none |
| Navigation, back, forward, reload | all Y | auto | `open@2`, `back`, `forward`, `refresh` | Y | Y | none |
| Scroll | CDT Y | auto, only moves over one viewport | `browser.scroll` | Y | Y | none (replay scrolls to elements itself) |
| Hover that opens a menu | PW Y; CDT, SIDE, UIV, PAD M | **manual only** ("Point at it") | `browser.hover` | Y | Y | **G3**: menus that open on hover are not recorded, so the click after them fails at replay |
| Focus a field | PAD M | no | – | – | – | not needed (typing focuses) |

### 2.2 Hard cases

| Case | Others | Jizza records | Action | Builder | Replay | Gap |
|---|---|---|---|---|---|---|
| Iframes, same and cross origin | all Y | auto (`element.frames` hops) | any | Y | Y | none |
| Open shadow DOM | CDT, PW, PAD Y | auto (`shadow` chain) | any | Y | Y | none |
| Closed shadow DOM | – | no (retargets to host) | – | – | – | **G11** (low; only CDP can enter) |
| Popups and new tabs | CDT, PW, SIDE, PAD Y | auto (`switchTo` on first action there) | `browser.switchTo` | Y | Y | none |
| Closing one tab (not the last) | CDT, PW Y | **no** | `browser.close {what:'tab'}` | Y | Y | **G5** |
| File upload | PW Y; SIDE, UIV P | auto (file name only, the file is a run input) | `browser.uploadFile` | **no** | Y | **G6**: builder can't add or edit an upload step |
| File download | PW, UIV Y | auto (click becomes a download) | `browser.download` | **no** | Y | **G6**: builder can't add or edit a download step |
| JS alert, confirm, prompt | PW (dismiss), SIDE, UIV, PAD Y; CiC blocks | **no** | `browser.handleDialog` | Y | Y | **G2**: recorded clicks that open a confirm hang or take the default at replay |
| Leave-page warning (`beforeunload`) | – | no | – | – | – | covered with G2 as a later item |
| Drag and drop | SIDE, UIV M | auto (HTML5 and pointer drags) | `browser.dragDrop` | Y | Y | across frames not supported (**G11**, low) |
| Hover menus | see 2.1 | | | | | **G3** |
| Infinite scroll | – | scroll only | `scroll {until}`, `clickItem {loadMore}`, `extractTable` paging | Y | Y | **G9**: no "keep scrolling until nothing more loads" |
| Seat maps, canvases | UIV visual | manual (tap a picture) | `browser.tapPoints` | **no** | Y | **G6** (part) |
| Sign-in, passwords, OTP, cards | PAD sensitive vars; UIV encrypted | auto, value never read; saved login chosen in review | `setText {secretRef}`; `signInLink`, `signInWindow`, `handOff` | Y | Y | none. Card fields are refused and handed to the person |
| Captcha, OTP, "verify it's you" | CiC hands to person | detected at replay | needs-user pause, `browser.ask` | Y | Y | none |
| Irreversible clicks (pay, place order) | – | auto flag | `meta.irreversible` | review | never retried | none |

### 2.3 Waits, checks, data and flow

| Capability | Others | Jizza today | Gap |
|---|---|---|---|
| Automatic waits | PW, CDT auto | replay waits for page settle and for each element (15 s default) | none |
| Wait for time, element, text, URL | all M | `browser.wait` in builder; recorder side panel offers time only | folded into **G1** (a check with a time limit is a wait) |
| Wait for one of several outcomes | – | `browser.waitFor` from the recorder | **G6**: builder has no editor for it |
| Check that something is shown | CDT, PW, SIDE M | "Add check" → `browser.exists`, which never fails | **G1** |
| Check text, field value, checked state, page address, title, count | PW, SIDE, PAD M | **no** | **G1**: no step can stop a run because the page says the wrong thing |
| Soft check (note it and go on) | SIDE `verify` | no | **G1** option |
| Only if shown / otherwise | SIDE, UIV M | `flow.if` on shown or missing | **G7**: conditions on text, number or URL |
| Read a value into a named variable | SIDE, UIV `store*` | `getText` output usable as `{{ nodes.x.text }}` in the builder | **G7**: name it while recording |
| Typed values (number, money, date) | – | `readAs` | none |
| Extract a table with paging | PAD Y | `browser.extractTable` (pages, CSV) | none |
| Loop over the rows or cards of a page | SIDE, UIV, PAD M | `fillRows`, `tableRow`; For each needs a child workflow made by hand | **G8**: "repeat these steps for each row", with next page |
| Loop over a spreadsheet | UIV `csvRead`, PAD | For each over a list input or connector rows | none |
| Values that change per run | PAD input vars | Make this an input, Make reusable | none |
| Retries | PAD on error, CDT timeout | per-step "Tries before giving up", permanent failure kinds not retried, failure card (Try again, Skip, Stop) | none |
| Element moved or renamed | SIDE, PAD fallbacks | up to 12 ways per element plus fingerprint, near-miss suggestions, Apply fix keeps old ways | none (ahead of the others) |
| Notes or narration on steps | Cowork voice | step labels only | **G10**: a note typed while recording, kept on the step |
| Run arbitrary JavaScript | CDT, SIDE, UIV, PAD | not offered | **not planned**: it would run code nobody reviewed in the person's signed-in browser |
| Export or import (DevTools JSON, Puppeteer) | CDT, PW | no | **G12** (later; plan 12 G8) |
| Set viewport, throttle network, emulate device | CDT, PW | no | not needed: Jizza runs in the person's own Chrome |
| Scheduling | CiC, PAD | timed runs, poll, schedules after the person allows | none |
| Oversized recorded step | – | dropped silently when over 60 KB after shrinking | **G13**: tell the person, keep a placeholder |

## 3. Gaps, and how each would be built

Each gap gets all five parts: recorder capture, workflow action, builder editor, replay, tests.

| Gap | Recorder | Action | Builder | Replay | Size |
|---|---|---|---|---|---|
| **G1 Checks** | Side panel "Add check" on a picked element offers: is shown, is gone, text contains or equals, field value, is ticked, plus page address and title. Each comes prefilled with what the page shows now | new `browser.assert@1` `{check, element?, text?, value?, urlContains?, titleContains?, count?, match, timeoutMs, soft, message}`. Fails with `check_failed`, never retried. `soft` notes the failure and goes on | palette entry "Check the page shows" with fields per check kind | extension polls until true or time is up, so it also serves as a wait | M |
| **G2 Dialogs** | while recording, watch alert, confirm and prompt in the page. Record `browser.handleDialog {answer, times:'once', promptText}` just before the click that opened it. Prompt text can be made an input. Text that looks secret is not kept | existing `browser.handleDialog` | exists | exists (one-shot answer) | S–M |
| **G3 Hover menus** | remember the element under the pointer whose hover made new things show. When a click lands on something that hover revealed, record `browser.hover` on the opener before the click | existing `browser.hover` | exists | exists | M |
| **G4 Keys** | record any key pressed outside a text field (not only Enter, Esc, Tab, arrows). Record Ctrl on a PC and Cmd on a Mac as `ControlOrMeta`, so a recording replays on either | `browser.sendKeys` accepts `ControlOrMeta` | exists | maps it to the replaying computer's key | S |
| **G5 Close tab** | closing a tab that isn't the last one records `browser.close {what:'tab'}` (after switching to it if needed) | existing | exists | exists | S |
| **G6 Builder parity** | – | existing `uploadFile`, `download`, `waitFor`, `tapPoints` | add palette entries and editors: upload (file from a run input or earlier step), download, wait for one of several outcomes, tap on a picture | exists | S–M |
| **G7 Value conditions and variables** | plan 12 G1 and G2 | `flow.if` with text, number or URL tests; "Read into…" names an output | condition editor | BRANCH on the read value | M |
| **G8 Loop over rows or cards** | plan 12 G3: mark a list, then "Repeat these steps for each item", with an optional Next page button and a maximum | For each over `listItems`, with inner locators relative to the item | For each shown inline | exists in the engine | L |
| **G9 Infinite scroll** | – | `browser.scroll {to:'bottom', untilStable:true, maxRounds}` | field on Scroll | extension stops when the page stops growing | S |
| **G10 Step notes** | side panel "Add a note to the last step" (typed) | `meta.note`, kept on the node | shown and editable on the node | – | S |
| **G11 Closed shadow, cross-frame drag** | via the debugger (CDP) | existing | – | CDP | M |
| **G12 Export and import** | – | JSON export, without personal values; import DevTools Recorder JSON into a draft for review | – | – | M |
| **G13 Oversized steps** | send a short placeholder step that says it was too large, instead of dropping it | – | – | – | S |

## 4. Phased plan

- **Phase 1, recorder parity (recommended now):** G1 checks, G2 dialogs, G3 hover menus, G4 keys,
  G5 close tab, G6 builder parity. After this, every event the other recorders capture is captured
  by Jizza or has a deliberate reason not to be. Changes land in both repositories: the extension
  for capture and replay, Jizza for the catalog, compiler, builder and tests.
- **Phase 2, data and flow:** G7 value conditions and variables, G8 loops over rows and cards with
  paging, G9 infinite scroll, G10 step notes, G13 oversized steps.
- **Phase 3, edges:** G11 closed shadow and cross-frame drag, G12 export and import.

Not planned: running arbitrary JavaScript, viewport and network emulation, and model-decided
replay (the way Claude's shortcuts work). Those break the "same steps every time" rule or aren't
needed in the person's own Chrome.

## 5. Phase 1: what was built

| Gap | Recorder (extension 0.39.0) | Action | Builder | Replay | Tests |
|---|---|---|---|---|---|
| G1 Checks | Check menu: **Check it is on the page** (now a real check), **Check what it says** (prefilled with what the page shows: text, a field's value, ticked or not), **Check the page address** | `browser.assert@1`. A failure is `check_failed`: permanent, never retried, no element fix. `soft` gives `passed: false` and the run goes on | "Check the page shows": what to check first, then only the fields that check needs | extension polls until it passes or 5 s is up (so it also waits) | extension unit and real-browser tests; catalog, validator, compiler and engine tests (hard check stops once, soft check goes on) |
| G2 Dialogs | a wrapper in the page's own world reports each dialog and the person's answer. An Answer pop-ups step (`times: "once"`) is placed **before** the step that opened it. A prompt asking for a secret keeps nothing, and becomes a required input `dialogAnswer` | `browser.handleDialog@1` | exists; review summarises it, `promptText` can be made an input | exists | real browser: confirm and prompt recorded, then replayed with no one at the page |
| G3 Hover menus | an opener is noted when the pointer enters it. A click inside a menu that hover revealed records `browser.hover { trusted: true }` on the opener first. Revealed means: hidden or missing on entry, the button says expanded, or the menu floats (CSS `:hover`). Not recorded for a menu opened by a click | `browser.hover@1` | exists | real pointer move, so CSS menus open | jsdom cases, plus a real browser with a CSS menu and a script menu, recorded and replayed |
| G4 Keys | any key outside a text field. Space, Page Up/Down, Home and End only when the page prevents the scroll. Shift characters are named by their key (`Shift+/`). Command on a Mac and Control elsewhere are written `ControlOrMeta` | `browser.sendKeys@1` | exists | `ControlOrMeta` pressed as that computer's shortcut key | unit and real browser |
| G5 Close tab | closing a tab that is not the last records `switchTo` (when needed), then `close { what: "tab" }`. A tab closing within 1.5 s of the person's last action in it closed itself and records nothing | `browser.close@1` | exists; a recording ending in a tab close still gets its final Close browser | exists | real browser, compiler |
| G6 Builder | – | existing actions | palette entries and editors for Upload a file (file input or an earlier step's file, Fit picture), Download a file, Wait until the page answers (outcomes, plus what each outcome does), Tap on a picture | exists | inspector tests |

Known limits (also in the extension's `OPEN_QUESTIONS.md`):
- A dialog a page shows while it loads after a navigation is recorded before the click. On a run,
  the answer is set on the old page and lost, so the run stops at the dialog.
- A floating panel inside a navigation item that was always visible gets a hover step, which the
  person can delete.
- Chrome does not say who closed a tab, hence the 1.5 s rule.
- `browser.assert` is not yet a yes/no check step with its own No path. A soft check's `passed`
  feeds a Branch instead.

## 6. Phase 2: what was built

Jizza side (server, builder, review). The extension side (capture, side panel, replay) is
`jizza-agent-browser` 0.40.0, built to the same contract (`docs/web-automation-v1.md`, "Recorder
Phase 2").

| Gap | Action | Compiler and review | Builder | Engine | Tests |
|---|---|---|---|---|---|
| G7a Number check | `browser.assert@1` `check: "number"`, `compare`, `number`; output `value` | review summarises it ("the number in Fare is at most 3000") | **Number** in Check the page shows: how to compare, and the number (mappable) | validator needs `compare`, `number` and an element | catalog, validator, inspector |
| G7b Value conditions | `flow.if { when: "check", check }` | soft `browser.assert` + Branch on `passed`; read back the same; **Change what it checks** in review; `check.text`/`check.number` mappable | – | the soft check's `passed` takes the branch | compiler, read-back, service, engine, review |
| G2 Named values | `meta.variable` on Read text | node id is the name, End output named after it; **Name this value**; **A value read earlier** in Make this an input compiles to `{{ nodes.fare.text }}` | – | – | compiler (pinning, clash, order), read-back, service (format, uniqueness, rename), review |
| G8 Loops | `flow.each` … `flow.endEach` | the steps inside are saved first as a child workflow (`RecordedLoops`), the recording reads the list and runs them per item; review shows the block indented with **At most** items | For each step shows the child by name | child runs in the parent's browser; runs unattended when the parent may and its fingerprint is the one pinned | compiler, read-back, service (save, edit), engine (per item, same session; unattended pin), delete cascade |
| G9 Infinite scroll | `browser.scroll@1` `untilEnd`, `pauseMs`, output `rounds` | – | **Keep scrolling until nothing more loads** (for to bottom) | – | catalog, inspector |
| G10 Notes | `meta.note` → `config.note` | **Add a note** / note under the step; side panel's note op accepted | the existing Note field | – | compiler, read-back, service, review |
| G13 Oversized steps | `meta.tooLarge`, `disabled`, `input: {}` | kept turned off (can't be turned on), "Too large to keep: record it again", Delete | – | validator skips turned-off steps | compiler, service, engine validator, review |

How the child workflow of a loop is kept part of the recording: its Start step carries
`recordedEach: true` and the recording's For each step carries `recordedEach: true` and the
child's `childFingerprint`. No column or migration was needed:

- The workflow list (`GET /api/workflows`, so Recordings › Saved and the Workflows page) and the
  chat workspace's list of workflows leave marked children out. The builder still opens one by id, and the For each step names it.
- Deleting the recording (`DefaultWorkflowRegistry.delete`) deletes its marked children. Saving an
  edit gives the existing child a new version, makes one for a new loop, and deletes the child of
  a loop taken out.
- Approval: rather than copying the recording's status to the child, `startChild` lets a child run
  under the recording's run when the For each step is `recordedEach` and pins the child's current
  graph fingerprint. Approving, enabling or allowing the recording unattended therefore covers
  exactly the steps it was saved with, by every route (approval, turning it on, library
  scheduling); a child changed on its own in the builder is refused until the recording is saved
  again.

Known limits:
- One loop level; a value read before a loop can't be used inside it, nor one read inside it after
  it (Phase 3). A condition that starts outside a loop must end outside it.
- A loop is not offered for **Record steps here** (inline insertion into a workflow): save the
  recording and run it as a step.
- Paging with a Next button is not a loop of its own: `loadMore { rounds, button }` on the list
  loads more before the loop starts.
- Each item runs one after another (`concurrency: 1`) and the first item that fails stops the loop
  (`continueOnError: false`); the For each step can be changed in the builder.
- The child's Start lists the recording's inputs again; renaming an input in the builder on one
  side only breaks the forward, so rename it by editing the recording.

## 7. Phase 3: what was built

The extension side (closed shadow roots, drags across frames) is `jizza-agent-browser` 0.41.0;
the Jizza side is the catalog text, values into loops, and export and import
(`docs/web-automation-v1.md`, "Recorder Phase 3").

| Gap | Recorder (extension 0.41.0) | Jizza | Review and Recordings page | Tests |
|---|---|---|---|---|
| G11a Closed shadow roots | records, picks and replays inside closed roots too | none: locators already carry `shadow` | – | extension |
| G11b Drag across frames | an HTML5 drag picked up in one frame and dropped in another records one `browser.dragDrop` with `to` in the other frame; "Drag this onto that" takes picks in two frames; replay uses real input | catalog description of `browser.dragDrop@1` | – | extension |
| G8+ Values into loops | – | the For each step's `inputExpr` gives `nodes.<name>`; the child's Start has a `map` input; inside, `{{ input.<name>.text }}`; read back as the value read earlier | **A value read earlier** inside a loop offers values read before it | compiler, read-back round trip, name clashes, engine (each item's step gets the value) |
| G12 Export | – | `GET /api/web/recordings/export/{id}`: steps with loops spliced in, inputs, nothing personal | **Export** on each saved recording | export stripping (defaults, recorded values, login ids, previews, file names, address queries, node ids, builder steps), file name, owner and kind checks |
| G12 Import | – | `POST /api/web/recordings/import` (≤ 1 MB): Jizza file or DevTools Recorder JSON, a draft in review with no browser (`deviceId` null, `imported` note, V110) | **Import** (file picker) opens the draft's review; the review says where it came from and what was not imported; steps can be turned off and on; a login's name is shown beside the choice | DevTools mapping (each step type, selectors, aria roles, xpath, pierce, shadow chains, frames, pop-ups, modifiers, skipped list, passwords), step checks, limits, export → import → save gives the same graph, page and review |

Known limits:
- An imported draft has no browser, so nothing in it has run: save it, then **Edit** it in a
  browser to step through it. A step inside a frame (DevTools) has to be picked again there.
- DevTools' `change` becomes typing even on a `<select>`; a dropdown may need its step changed.
  `waitForElement`'s `count`, `assertedEvents` and per-step timeouts other than
  `waitForElement`'s are not carried over. A field is taken as a password by its selectors or name
  (password, PIN, one-time code); one named otherwise keeps the text DevTools wrote down.
- Export keeps labels and typed text of fields that are not inputs, which can still say what was
  done (for example a search typed in). Only a list choice's label loses the item recorded.
- An export has no builder steps (Notify, Run a workflow) and no builder settings (retries,
  timeouts) on steps; they are listed or left as Jizza's defaults on import.
- A username from a saved login comes back turned off until a login is chosen, and saved logins
  are matched by name only on export: import offers the logins of every browser the person has.
- Like any draft, an imported one is discarded after 7 days in review untouched.

## Sources

- [S1] Claude release notes, Dec 18 2025: https://support.claude.com/en/articles/12138966-release-notes
- [S2] Anthropic Academy, Claude for Chrome tutorial: https://academy.claude.com/tutorials/simplify-your-browsing-experience-with-claude-for-chrome
- [S3] Get started with Claude in Chrome: https://support.claude.com/en/articles/12012173-get-started-with-claude-in-chrome
- [S4] Claude Code, Chrome integration: https://code.claude.com/docs/en/chrome
- [S5] Use custom skills (Record a skill): https://support.claude.com/en/articles/12512198-use-custom-skills ; Cowork changelog: https://claude.com/docs/cowork/changelog
- [S6] DevTools Recorder reference: https://developer.chrome.com/docs/devtools/recorder/reference
- [S7] Puppeteer Replay schema: https://github.com/puppeteer/replay/blob/main/src/Schema.ts
- [S8] Playwright codegen: https://playwright.dev/docs/codegen
- [S9] Playwright codegen source, `packages/isomorphic/codegen/actions.d.ts` (microsoft/playwright)
- [S10] Selenium IDE commands: https://www.selenium.dev/selenium-ide/docs/en/api/commands
- [S11] Selenium IDE: https://www.selenium.dev/selenium-ide/
- [S12] UI.Vision docs: https://ui.vision/rpa/docs/selenium-ide/ , https://ui.vision/rpa/docs/xclick
- [S13] Power Automate Desktop: https://learn.microsoft.com/en-us/power-automate/desktop-flows/recording-flow , https://learn.microsoft.com/en-us/power-automate/desktop-flows/actions-reference/webautomation
