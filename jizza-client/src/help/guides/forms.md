---
title: Forms
summary: Build a form from fields or from a workflow's steps, publish it at a link, and start workflows with what people send.
section: Automation
order: 20
updated: 2026-12-07
---

## What it is

A form is a page anyone can fill in at its link, without a Jizza account. Every response is kept under the form's **Responses**, and it can start one or more of your workflows with the answers as their input.

Open [Routines › Forms](/forms) and choose **New form**:

- **Blank form**: drag fields in from the left panel.
- **From a workflow**: pick one of your workflows. Its steps are listed on the left, and dropping a step makes the fields it needs for you.

## Building a form

The left panel has two tabs:

- **Fields**: every kind of question, grouped by what it is for. **Text** (Short answer, Long answer, Email, Phone, Name, Address, Web address, Formatted text), **Choices** (Dropdown list, Pick one, Pick several, Tick boxes, Yes or no box, From another form, Table of rows), **Numbers & money** (Number, Decimal, Money, Percent), **Dates & times**, **Files & signatures** (File, Picture, Signature, Voice recording, Video, QR or barcode), **Worked out by Jizza** (Calculation, Response number) and **Layout** (Section heading, Note).
- **From a workflow**: each of your workflows with its steps.

Drag a field onto the form, or click it to add it at the end. Drag a field by its handle to move it.

### The field panel

Select a field to open its panel on the right. Every field's panel has the same parts in the same order:

- **The header** says the kind of field and reads its settings back in one sentence, such as "Asks for an email address. Must be answered. Saved as email."
- **Answer goes to** names the workflow that reads the answer, or the step setting it fills.
- **Question**: the question, the example shown in the box, and the help line under it.
- **Answer**: the field's own settings, such as its choices (one box each, drag to reorder), currency, table columns, the form to pick from, or the calculation.
- **Rules**: **Must be answered**, and at least / at most or most characters where they apply.
- **Gives back** (folded): the name the answer is **saved as**. A workflow reads it as `input.<saved as>`, for example `input.email`. Changing it stops workflows that use the old name from finding it.
- **More** (folded): the field type and ID, **Duplicate** and **Remove field**.

The footer says whether the field is **Ready**, or what it still needs. A field that needs something opens the part to fix, and the top bar shows how many fields need attention; click it to go to the first one.

With no field selected, the panel shows the form itself: **About this form** (name and intro), **After sending** (button words and thank-you message), **Starts workflows** and **More**.

A **Calculation** works out a value when the form is sent, from the other answers: `input.price * input.quantity`. A **Response number** numbers each response, from the number you choose. Files, pictures, voice recordings, videos and signatures can be up to 3 MB each.

## Questions suggested from a workflow step

On the **From a workflow** tab, drag a step onto the form. Jizza suggests one question for each setting of that step that takes data, such as a notification's message, a webhook's URL, a service action's arguments or the start step's inputs. They appear together, marked as suggestions.

- **Keep all** (at the top of the group) keeps every suggested question.
- **Keep** or **Remove** on a question (or in its panel) keeps or drops just that one.

Suggested questions are not on the published form until you keep them. When the form starts that workflow, each kept question fills its step setting with what was typed. The workflow itself is not changed: the answer is used for that run only, and what people type is always treated as text, never as a formula.

Adding a step from a workflow also makes the form start that workflow, unless another form already starts it.

## Publishing

The top bar says where the form stands, such as **Draft, not published yet** or **Published · changes not saved**. **Publish** gives the form a link; after changes, **Publish changes** saves and publishes them. **Copy link** copies the link. To take the form down, open the form's panel and choose **More › Take the form offline**; publishing again brings back the same link. Use **Preview** to see the form as people will, and **Responses** to see what they sent.

## Starting workflows

A form starts a workflow only while the workflow is **on**. Under **Starts workflows** (in the form's panel, shown when no field is selected), choose **Start another workflow** to add one, and switch each one on. The cross beside a workflow stops this form starting it.

You can also do this from [Routines › Workflows](/workflows): each workflow has an **On/Off** switch and a **Starts when** picker for its form.

- Turning a workflow on holds for its current steps. Saving changes in the builder keeps it on.
- A workflow that is off can still be run by hand to test it.
- Each response shows the runs it started, with a link to the run log, or why a workflow didn't start.
