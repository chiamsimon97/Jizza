---
title: The workflow builder
summary: Build a workflow by dropping steps onto steps and wires. Undo, copy and paste, full screen, and the keys for each.
section: Automation
order: 24
updated: 2026-11-24
---

## One view

A workflow opens straight into the builder. Steps run top to bottom from **Start**, joined by wires. Every workflow, simple or with branches, paths and service actions, opens here. There is no separate step list or canvas to switch to.

Workflows saved before this change open as they were. Their steps, wires, groups, notes and wire labels are all kept.

## Add steps

- **Drag** a step from **Add a step** on the left onto a step (it goes after it) or onto a wire (it goes between the two steps).
- **Click** a step on the left to add it after the selected step.
- Press **Tab**, click **+** at the top, or right-click empty space and choose **Add a step** to pick one from a searchable list. Choosing an agent adds an agent step that already knows who does it.
- Choose **Record steps here** in that list to record web steps in the browser; they go straight into this workflow.
- Drag from a step's exit dot and let go on empty space to add the step that comes next.

To wire and re-wire steps by hand, see [Wiring steps](/help/wires-rewiring).

## Edit steps

Double-click a step, or hover it and click the pencil, to open its settings. Right-click a step for more:

- **Configure using Jizza**, to have Jizza fill in the step with you.
- **Add note** or **Edit note**. A step with a note shows a small pencil.
- **Clone**, **Copy**, **Delete** and **Disconnect** (takes every wire in and out of the step off).
- **Branch by button clicked**, on a web step that clicks one of several buttons: adds a path for each button.
- **Pick steps from here**, on a step that splits the flow: picks it and every step after it.
- **Group this step**, **Remove from group** and **Lock group** (see [Step groups](/help/step-groups)).

### A step's settings

Every step's settings are laid out the same way, so you know where to look whatever the step:

- **At the top**: the kind of step, its name (click it to rename), a sentence that says what the step will do with the values it has now, and what it can do to the world (**Reads only**, **Updates**, **Sends**, **Moves money** and so on, as your guardrails see it).
- **Runs on**: the browser, device, agent or MCP server the step works on. Steps Jizza runs itself say so.
- **What to do**: the essentials of the step.
- **Target**: on web steps, the element on the page. **Edit selectors** holds the technical rules Jizza uses to find it.
- **Inputs**: values the step uses, typed or put in from earlier steps.
- **Gives back**: what later steps can put in from this one, with the values from the last run.
- **Timing & reliability**: time limits, how many times to try and how long to wait between tries.
- **If it fails**: ask you what to do, or stop the run, and what happens when you don't answer in time.
- **Paths out**: where the run goes next, including side paths.
- **More**: a note, going back, the step's ID (to copy into a formula) and, on web steps, **Change step type**.

Sections you rarely change are folded, with a one-line summary beside the title; they open by themselves when something inside needs fixing. The bottom of the panel says in words what is still missing before you can save. Web steps have **Test step** there too.

A step with something to fix has a red dot and a red edge; hover it to see why. That includes an agent step whose agent is paused, archived, still a draft or gone.

## Pick several steps

Drag a box on empty space, Shift+click steps, or press **Ctrl+A** (**⌘+A** on a Mac). Picked steps can be grouped, copied, cloned or deleted together.

## Undo, copy and paste

- **Undo** and **Redo** are at the top, and on **Ctrl+Z** and **Ctrl+Shift+Z** (or **Ctrl+Y**).
- **Ctrl+C** copies the picked steps, and **Ctrl+V** pastes them, in this workflow or in another one.
- **Ctrl+D** clones them, and **Delete** or **Backspace** deletes them. Where it can, the steps either side of a deleted step stay joined.

The keys work once you have clicked in the builder, and not while you are typing in a box.

## See the whole workflow

- **Full screen** (top right) gives the builder the whole window. Esc goes back.
- Steps stay where they are when you wire, re-wire, add or delete steps. Only dragging a step or **Auto align** moves them. A new step goes in the nearest free spot.
- **Auto align** lines every step up top to bottom again after you have moved some by hand.
- **Preview path** walks the wires from Start without running anything.
- After a run, the steps it went through are marked **Done**, **Running**, **Waiting for you**, **Failed** or **Skipped**, and arrows follow its path. A folded group shows how its steps did. **Hide on wires** turns this off.
- The keyboard button at the top lists every shortcut.
