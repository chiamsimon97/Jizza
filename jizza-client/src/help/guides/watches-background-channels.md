---
title: Watches, background work and Telegram
summary: Let an agent judge new emails and other items, have Jizza work on big asks while you're away, message Jizza from Telegram, and set Away mode.
section: Getting started
order: 32
updated: 2026-12-11
---

## Watches

A watch sits on an agent and looks at each new item a **When something new arrives** check finds, for example new emails (set the check up under [Apps](/connectors)). Open the agent, then the **Watches** tab, and add one:

- **Rules** filter first and never use AI: "from contains acme.com". An item that fails a rule is skipped, and the list says which rule.
- **Instructions** say what matters, in your words.
- **It may** lists what the agent can choose: tell you now, draft a reply for your approval, start a workflow you listed, or save it for your morning brief. It can't do anything you didn't tick.
- For drafts, choose the app action that sends the reply and what to send. `{{draft}}` is the approved text, and `{{item.from}}` and similar come from the item. Nothing is sent until you approve it, and an approved draft is sent once.

Every decision shows its reason under **Recent decisions**. Workflows stay fixed: a watch can only start one you listed, and the workflow runs its own steps. Each watch has a monthly AI spend limit.

## Background work

For a big ask, like "research ten CRM vendors", Jizza can offer to work on it in the background. You get an approval with the parts, an estimate and the limits. Once you approve, open **Tasks › Background** to see the checklist and what each part found. You can also start a background task there yourself.

A task stops at its time limit (2 hours unless you choose another) or its AI spend limit, and tells you when it's done or stuck. **Go on** continues a stuck or paused task with a fresh allowance. If Jizza restarts while working, the task picks up by itself and checks the interrupted part before redoing it.

## Telegram

In [Settings › Channels](/settings/channels), **Link a Telegram chat** shows a code. Send it to the Jizza bot from your Telegram account (or tap the link that fills it in). Only linked chats are heard; messages from anyone else are ignored.

- Messages you send there go to Jizza with the same memory and chats. A reply to one of Jizza's messages continues that chat. When it's unclear which chat you mean, Jizza asks with buttons.
- Approvals come with **Approve** and **Decline** buttons; anything that needs a form opens in Jizza. Reply to a question with your answer.
- For each linked chat, choose what it gets: everything, questions and urgent notes, urgent only, or nothing.

Telegram needs the server to have a bot: whoever runs Jizza creates one with @BotFather and sets `JIZZA_TELEGRAM_BOT_TOKEN`. Without a public address Jizza polls Telegram; with one, set `JIZZA_TELEGRAM_WEBHOOK_SECRET` and point the bot's webhook at `/api/webhooks/telegram`.

## Away mode

Also in Settings › Channels. While you're away, everyday updates wait for your morning brief, and questions reach every linked chat that isn't set to Nothing, even one set to urgent only.
