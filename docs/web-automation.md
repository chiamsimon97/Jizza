# Web automation: a short guide

Web automation lets a workflow work in your own Chrome, with the same steps every time. Nothing
decides on the fly; each step is one you can see and change.

## Add a browser agent

1. Install the Jizza Browser Agent extension in Chrome.
2. In Settings › Agents choose **Create agent**, then the **Browser** tab, and follow the steps.
3. The agent shows as online when Chrome is open.

## Build with steps

In the workflow builder open the **Web Automation** group: Open URL, Click, Type text, Read text,
Read a table, Check the page shows, Wait until the page answers, Upload a file, Download a file,
Tap on a picture and more. Each step with an element has **Pick on page**: Chrome opens, you click
the element, and the step stores how to find it. **Test step** runs it once.

- **Upload a file** puts a file on the page: a run input of type File (chosen on each run) or a
  file an earlier step downloaded. It can shrink a picture to the site's limits first.
- **Download a file** clicks the element that downloads it, or fetches its address. The file is
  kept with the run for later steps.
- **Wait until the page answers** waits for the first of several outcomes (some text, an
  element, part of the address) and says which one showed. Each outcome can carry on or stop the
  run with a message.
- **Tap on a picture** is for seat maps and the like: each run shows you a picture of the area
  and the browser clicks where you tap.

## Checks

**Check the page shows** makes sure the page says what it should before the run goes on. Choose
what to check: an element is shown or gone, its text, a field's value, a box is ticked or not,
or the page's address or title. Text checks compare with **Contains**, **Equals** or **Matches
pattern**, and can ignore case. The expected text can be a run input or an earlier step's value.

The step keeps looking until the check passes or its time is up (5 seconds unless you change it),
so it also works as a wait. When it fails:

- **Stop the run** (the default): the run stops at the check with its message. It is never tried
  again by itself, as the page would only say the same thing.
- **Note it and go on**: the run carries on, and the step's `passed` output is false for a later
  step, such as a Branch, to use.

While recording, **Add check** in the side panel adds the same step, filled in with what the page
shows then.

## Dialogs, hover menus, keys and tabs

The recorder keeps these as steps you can see and change:

- **Pop-ups.** When a click opens an alert, a confirm or a prompt, the recording gets an "Answer
  ... with OK" step just before that click, so the run answers it the same way. What you typed
  into a prompt can be made an input. If it looked secret it is not kept, and each run asks for
  it.
- **Menus that open on hover.** Pointing at a menu and clicking one of its items records a "Point
  at ..." step before the click, so the menu is open when the run clicks.
- **Keys.** Keys pressed outside a text box (a site's own shortcuts, Space, Page Down, F-keys)
  are recorded. A shortcut with Cmd on a Mac or Ctrl on a PC is kept as Ctrl or Cmd, so it works
  on either.
- **Tabs.** Closing a tab that is not the last one records a step that closes that tab; the rest
  of the browser stays open.

## Record a task

1. Open **Recordings** and press **Record**. Choose your browser, a start page and a name.
2. Do the task in Chrome. Press **Stop** when done.
3. Review the steps: rename, reorder or delete them. Use **Make this an input** for a value you
   want to change on each run, such as an invoice number. Choose a **saved login** for each
   password; passwords are never stored in the recording.
4. **Save as module.** It is an ordinary workflow you can run, schedule, use in "Run a module" or
   "For each", and open in the builder.

In the builder, **Record steps here** (in the add-step list) records straight into the workflow
you are editing.

### Record from chat

Tell Jizza you want to show it a task. It starts a recording in your browser agent and puts a card
on the screen with **Stop** and **Open review**. Do the task in Chrome and press **Stop**; **Open
review** takes you to the review of that recording.

If a saved recording already does what you ask, such as "download last month's invoices", Jizza
offers to run it and runs it only after you say yes. Clicking and typing in your browser from chat
always asks for your approval.

### Lists made of cards

From browser agent 0.4.0, a plain click on one item of a list the page repeats (movie cards, a
date strip, the showtimes of one theatre, a dialog's choices) is recorded as
`browser.clickItem@1 { item, within? }` with `meta.list { title, kind, count, inputName,
withinTitle?, withinInputName? }`. Review offers `item` and `within.item` as inputs (mapping keys
are dotted paths into the step's inputs; `StepCompiler` writes `{{ input.name }}` at that path),
and **Make reusable** maps every list choice at once, keeping the recorded items as defaults. An
older Click step can be switched to **Choose the item at run time** in the builder; it now starts
with the item the click recorded.

From browser agent 0.5.0, **Mark a list** in the side panel lets the person show the recorder one
item and the card of the outer list it sits in. Such steps carry `itemCss` and `within.itemCss`
(CSS patterns for the items and cards) and `meta.list.marked`. The catalog accepts both. The
engine lists the outer cards with `within.itemCss` and the items with `itemCss`
(`DeviceActionNodeExecutor.listInput`), and the approval form never shows them (`WebStepForm`
plumbing). The builder shows them as editable **Item/Card pattern (CSS)** fields. **Load cards / items from the page**
runs `browser.listItems@1` as a test step on the chosen browser, so a theatre and then its
showtimes are picked from what the page shows.

## Conditions on what the page says

A condition can depend on what the page says, not only on whether an element is there: **Only if
"Status" says "AVAILABLE"**, **Only if the page address has "/results"**, **Only if "Fare" is at
most 3000**. In review, **Change what it checks** sets the text it expects (contains or is
exactly) or how a number compares (less than, at most, equal to, at least, more than). The
expected text or number can be a run input or a value read earlier.

A number is the first one the element shows: currency signs and spaces are ignored, "1,234.50"
and "1.234,50" both read as one thousand two hundred and thirty-four and a half. When the
condition does not hold, the steps inside are skipped (or the "Otherwise" steps run); it never
stops the run. The builder's **Check the page shows** has the same **Number** check.

## Named values

**Read text** can read into a named value: in review, **Name this value** (or "Read text into a
named value" in the side panel). A later step can then use it: in **Make this an input**, choose
**A value read earlier** and pick it, as the text read or, when the step reads it as a number,
money or date, as that value. No input is asked for. The workflow also returns the value under
its name.

Names use letters, numbers and underscores and are unique in the recording. Renaming one
renames it where it is used; a name still in use can't be taken away.

## Repeat for each item

**Repeat for each "Invoice"** goes through a list on the page (rows, cards) one item at a time,
running the steps inside for each, in the same browser. Mark the list, choose repeat, record the
steps for the first item, then end the loop. Inside, choosing from the same list chooses each
item in turn; any step can also use the item's name and its place.

Review shows the loop as a block with its steps indented, and **At most** items (50 unless you
change it, up to 200). A loop can't be inside another one yet.

A named value read before the loop can be used inside it: choose it under **A value read
earlier** as for any step. Each item's run is given it as it was read. A value read inside the
loop is read once per item, so it can't be used after the loop.

When saved, the steps inside become part of the recording, kept as a workflow of their own that
the recording runs once per item. They are not listed separately: they run, and are deleted, with
the recording, and they run unattended whenever the recording may, as long as they are the steps
it was saved with.

## Drag and drop across frames

**Drag this onto that** works between frames too, for example from a list on the page onto a
board inside an embedded frame: each end is found from the top page through its own frames. A drag
across frames always uses real mouse input. The recorder records one such drag when you pick
something up in one frame and drop it in another. Elements inside closed shadow roots (components
that hide their insides from the page) are recorded, picked and found again like any other.

## Scroll until nothing more loads

For pages that load more as you scroll, **Scroll** to the bottom with **Keep scrolling until
nothing more loads**: it scrolls, waits (800 ms unless you change it) and scrolls again until the
page stops growing, at most the number of scrolls set. The recorder records it that way when you
scroll to the very end of a page that grew while you scrolled.

## Notes

Any step can carry a note saying why it is there: **Add a note** in the side panel (on the last
step) or in review, and **Note** in the builder. Notes never change what a step does.

A step too large to send while recording is kept, turned off, with the message **Too large to
keep: record it again**. Delete it, and record that part again.

## Export and import

**Export** on a saved recording (Recordings › Saved) downloads it as `<name>.jizza.json` to share
or keep. The file holds what the steps do: their actions, elements, labels, notes, named values,
loops, conditions and the inputs it asks for. It holds nothing of yours: no input defaults or
values recorded beside them, no saved login ids (only the login's name, and whether its username
or password was typed), no page pictures, no names of files you uploaded, no queries in page
addresses and no ids from your account. Steps added in the builder that a recording can't show (a
Notify, Run a workflow) are left out and listed in the file.

**Import** on the Recordings page takes a JSON file of at most 1 MB and makes a draft to review,
with no browser needed:

- a **Jizza recording file** (as exported). Its inputs come back with no default, so each run asks
  for them until you set one. A password step needs a saved login chosen again; a username typed
  from a saved login starts turned off until you choose the login.
- a **Chrome DevTools Recorder** recording (Recorder panel › Export › JSON). Clicks, typing, keys,
  scrolling, hovering, waiting for an element, new pages, pop-ups and closing a tab become steps.
  The window size, network speed and page scripts have no Jizza step and are listed as not
  imported. A step inside a frame keeps its place but starts turned off, with a note to pick its
  element again; so does a step whose element the file did not describe in a way Jizza can use. A
  password DevTools wrote down is never kept: choose a saved login for it.

The review says where the draft came from and what was not imported. Nothing in it has run yet:
save it, then **Edit** it in a browser to step through it before relying on it.

## When a page changes

Sites change. When a step can no longer find its element, Chrome looks for elements that look like
it (same kind, similar text and position) and suggests them. Jizza never picks one for you:

1. The run stops at that step, and you get a notification such as "Step 4 of Supplier invoices
   could not find Submit order. Review a fix".
2. **Review fix** opens the workflow on that step. The run history shows the same link, with the
   error in words and a screenshot of the page.
3. Choose the element that is the right one and press **Apply fix**, or **Dismiss** if none is.

Applying saves a new version of the workflow. The step tries the element you chose first and keeps
its old ways of finding the element as fallbacks, so it still works if the page changes back. A
workflow that was reviewed goes back to review with the change. There is at most one open fix per
step; if the step fails again before you decide, the suggestions are refreshed.

Two options are off unless your server turns them on:

- `jizza.webauto.ai-fix-ranking`: the small model orders the suggestions by comparing labels and
  nearby text. It only changes the order you see.
- `jizza.webauto.fast-replay`: a module made only of web steps is sent to Chrome as one batch,
  which is quicker. Steps that need your approval, or that use an earlier step's output, still go
  one by one, and so does everything after a step that fails. It needs a browser agent that offers
  `browser.runSteps` (extension milestone B9).

## Good to know

- A saved recording asks before each run and does not run on a schedule until you allow it.
- Steps that change a site (clicks that submit, typing) go through your guardrails like any other.
- Drafts you leave for 7 days are removed.
- A failed web step shows in the run history with what went wrong in words and a screenshot of the
  page, when the browser took one.
- Passwords come from saved logins and are never stored in a recording or a workflow.
