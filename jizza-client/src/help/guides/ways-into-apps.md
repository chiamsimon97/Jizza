---
title: How Jizza reaches your apps
summary: Jizza tries an MCP connector first, then an API connector, then an RPA agent replaying your recording. See each app's ways in and pin the one you want first, or the only one.
section: Connectors
order: 15
updated: 2026-12-10
---

## The order Jizza tries

An app can often be reached more than one way. Jizza tries them in this order:

1. **MCP connector**: an MCP server you added in [Apps](/connectors).
2. **API connector**: a connector you set up with the app's API and your sign-in.
3. **RPA agent**: the browser extension, the Windows agent, the Mac agent or a phone agent works the app's own screens, replaying steps you recorded or clicking and typing step by step.

Your agents use the first way that is ready. They use a later way only for a job the first one has no tool for. Your guardrails still decide what they may do without asking you, whichever way they use.

## Seeing your apps

Open [Settings › Ways into apps](/settings/apps). Each app shows its three ways:

| What you see | What it means |
| --- | --- |
| **12 tools**, **4 actions**, **2 recordings** | The way is ready and offers that much |
| **Not ready** | It exists but is signed out or switched off. Reconnect it in Apps |
| **None** | There is no way of that kind for this app yet |
| **Tried first** | The way your agents use first |

Jizza puts an MCP server, an API connector and recordings together under one app when they share a web address, such as `mcp.zoho.com`, `api.zoho.com` and `www.zoho.com`.

## Changing the order

Use **Order** on the app's card:

- **Try the API connector first** puts that way at the front and keeps the others as fall-backs.
- **Use only the API connector** keeps the app's other ways away from your agents.
- **Standard** goes back to MCP, then API, then RPA.

## When an app has no way in

Ask Jizza in chat to work in the app. If it has no way in yet, Jizza says so and offers to connect it in Apps or to record the steps with an RPA agent you have paired in [Devices](/settings/devices).

## Apps your organization lends you

If you belong to an organization, it may lend you some of its own connections (its Jira, its CRM) for its jobs. They show under **Lent by your organization** on the same page. Your agents may use them only for a job of that organization you are working on, every use is written on the job, and if the organization asked for it, each change waits for your yes. See [Lend apps to job titles](/help/lend-apps-to-job-titles).
