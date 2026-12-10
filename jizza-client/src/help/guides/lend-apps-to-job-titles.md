---
title: Lend apps to job titles
summary: Let members' own agents use the organization's connections for its jobs, by job title, with every use written on the job.
section: Organization
order: 40
updated: 2026-12-10
---

## Why lend

An organization account has no agents of its own. Each member has their own agents, which use their own connections. When the organization connects an app for everyone (its Jira, its CRM, its billing system), lending it is how members' agents get to use it, and only for the organization's jobs.

## Lend an app

You need to be the Owner or an Admin.

1. While you are in the organization, add the connection in **Settings › Connectors**: an MCP server or an API connector.
2. Open **People › Apps for job titles**.
3. Under **Lend an app**, choose the app and the job title it goes to, or **Everyone in the organization**.
4. Tick the tools to lend, or leave them all unticked to lend every switched-on tool.
5. Keep **Ask the person first** on if each change should wait for the member's yes.
6. Press **Lend**.

Everyone in the organization can see what is lent. **Take back** stops members' agents using it at once.

## What members see

- The member's agents get the tools next to their own, marked as lent by the organization.
- A call works only for a job of the organization with a stage the member is working on now. Anything else is refused.
- Each use is written on the job's history, such as "Used create issue in Acme Jira, lent by the organization (MCP connector)".
- In **Settings › Ways into apps** the member sees the apps lent to them.

## How work reached apps

When a member's agent hands a stage back, the job records which apps it reached and how: MCP connector, API connector or RPA agent. People who may see insights find a summary under **Jobs › Overview › How work reached apps**. It counts calls; it never names people or shows what was sent.
