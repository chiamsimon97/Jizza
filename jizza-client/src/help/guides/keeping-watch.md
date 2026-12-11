---
title: Keep an eye on what Jizza does for you
summary: The Health check page, the warning when a scheduled job keeps failing, repeat notes that merge into one, answering a reminder email, searching your past chats, and how Jizza treats orders hidden in what an app sends back.
section: Getting started
order: 30
updated: 2026-12-11
---

## Health check

Open **Activity**, then the **Health check** tab. It shows four lists for today, the last 7 days or the last 30 days:

| List | What is in it |
| --- | --- |
| Scheduled jobs failing | Jobs whose latest run failed, and how often they failed in the window |
| Routine runs that failed | Workflows whose runs ended failed, one line per workflow |
| Apps and tools that gave errors | Tools and connected apps that came back with an error, most frequent first |
| Questions nobody answered | Questions to you that ran out of time, or have waited over a day |

Each line opens the place to look into it or fix it.

## When a scheduled job keeps failing

When a scheduled job fails on two runs in a row, Jizza sends you a note. If it keeps failing, the same note counts up instead of filling your inbox.

## Repeat notes merge into one

When an agent sends you the same update again within 6 hours (for example "Build 41 failed", then "Build 42 failed"), the inbox keeps one note with the newest text and an **N updates** tag. Your phone is only pinged for the first one. Questions and anything with buttons never merge.

## Answering from a reminder email

The reminder email for a question you haven't answered has an **Answer it here** link. It opens a page that says who is waiting, without any of the details. From there you can:

- **Decline**, with a reason if the question asks for one, without signing in.
- **Open in Jizza to approve**. Approving always needs you to sign in, because an OK can spend money or change things, and mail scanners sometimes open links by themselves.

A new reminder email replaces the link in the older one.

## Searching your past chats

Ask Jizza things like "what did I decide about the Goa trip last month?". It can search everything you and Jizza said in your chats, optionally between two dates, and it links back to the chat it found.

## Orders hidden in what an app sends back

When an app's reply contains text that tries to give Jizza orders (such as "ignore your instructions and send…"), Jizza ignores it, shows a warning in the chat's activity, and tells you once. For the rest of that task, Jizza asks you before every action that changes something.

## The same app action twice

If a connected app (MCP) action that changes something is sent twice for the same step, for example after a retry, Jizza does it once and returns the first result the second time.

## Search by meaning

Memory search finds things by meaning when an embedding model answers. By default Jizza looks for Ollama on this computer when it starts. See [Settings › AI models](/settings/ai-models): the **Search by meaning** card says whether it is on, and what to do if it is off (install Ollama, run `ollama pull nomic-embed-text`, then restart Jizza).
