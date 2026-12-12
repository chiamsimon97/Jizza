---
title: Let Jizza keep up with things on its own
summary: Continue a reply cut off by a restart, start a workflow when something new arrives in a connected app, the morning brief, check-ins, the Days diary and recipes.
section: Getting started
order: 31
updated: 2026-12-11
---

## Continue after a restart

If Jizza stops while it is answering you (for example the computer restarted), the reply says **Jizza was interrupted by a restart** with a **Continue** button. Continue picks the work up once: Jizza is told which steps had already finished so it does not do them again, and it checks any step that was still running before trying it again.

## When something new arrives in a connected app

Open [Connectors](/connectors), choose a connected app, and use **When something new arrives** to add a check. Pick one of the app's reading actions (for example "list messages"), and say where the list of items is and which field is each item's id if Jizza can't tell. **Test** shows what it would see now.

The first check only takes note of what is already there. After that, each new item starts the workflows that use this check: in the workflow's **Starts when** choose the check, just like any other app trigger. Each item starts a workflow once. Checks only use actions that read, never ones that change something.

## Morning brief

In [Settings › General](/settings/general), **Morning brief** collects updates that can wait and sends them together once a day, each with a link to the original. By default it is on at 8:00 and only keeps updates marked as able to wait. Turn on **Also keep everyday updates** to keep routine notes too. Questions, urgent notes and anything with buttons are never held back. **Send it now** sends it straight away.

## Check-ins

Also in Settings › General. When on, Jizza looks every so often (30 minutes by default, 8 AM to 8 PM) at questions waiting for you, jobs about to run, jobs that keep failing and your standing instructions, and tells you only if something needs you. Every check-in note says why. Check-ins use the cheapest model, stop for the month when they reach the monthly limit you set, and never run anything.

## Days

On the [Memory](/memory) page, **Days** shows a few lines about each day, written each night from your chats, workflow runs and answers. You can edit or delete an entry; an edited entry is never rewritten. Jizza is reminded of the latest two days when you chat.

## Recipes

Open an agent and the **Recipes** tab. A recipe says, in your words, when to use it, the steps, how the answer should look and which apps to use. When your request matches a recipe, the agent follows it and says "Using your … recipe". A recipe that never changes can become a fixed workflow: **Turn into workflow** asks Jizza to draft one for you to review. Versions, suggested recipes and shared recipes are in "Recipes that improve, shared recipes and safer runs".
