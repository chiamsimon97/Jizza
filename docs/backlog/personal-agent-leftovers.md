# Backlog: personal agent plan, what we left for later

Source: the gap plan "Jizza vs personal AI agent design" (https://claude.ai/artifact/6rmm9E5N6wSX2hb9S4Dhua).
All four phases are built and merged into release/M4_0_0 (PRs #249, #250, #251, 11 Dec 2026).
These items were left out on purpose or only partly done. Next free migration: V131.

## Channels (Phase 4 follow-ups)

1. **WhatsApp channel (G36).** Telegram proved the gateway. WhatsApp needs a Meta business account, paid conversations and approved message templates. Add it as a second kind in `channel_links` beside the Telegram client, with the same code linking, choices and Approve/Decline buttons.
2. **Slack channel (G36).** Suits work use and organization mode. It needs a Slack app, OAuth per workspace, and channel or DM routing.
3. **Phone Chat tab (G35).** Skipped, because mobile work was paused on 14 Nov and messaging apps cover the phone for now. If mobile work restarts, add a Chat tab in the Android and iPhone apps that continues the same conversations as the web.
4. **Edit a draft before approving.** A watch's draft is sent as written, and today the only way to change it is to decline with a note. Let the approval card (web and Telegram) take edited text, carried through `PermissionAnswered` to the send.

## Evals (Phase 3 follow-ups)

5. **Pass rates in Settings › AI models (G46).** The weekly evals write their reports to the GitHub workflow's report files only. Store each run's pass rates and show the latest per set.
6. **Run evals after every prompt or model change (G46).** Today they run weekly and on demand. Trigger a run when a prompt file or the model settings change.
7. **Turn on the weekly run.** Add the `ANTHROPIC_API_KEY` repository secret; until then `weekly-evals.yml` skips itself.

## Open questions from the plan not yet built

8. **Organization members.** Do channels, watches and check-ins apply to members in org mode, and can an owner turn each off? The suggested answer was yes, with an owner switch per feature. Not built.
9. **Diary privacy (G7).** The suggested answer was to keep Days entries 90 days, personal only, never shown to org admins. Entries are personal today, but there is no 90-day clean-up yet.

## Smaller gaps noted while building

10. **Background task spend (G18).** A part's spend counts all of the person's AI use while it runs, which slightly overcounts. Tag model usage with the job id and count exactly.
11. **Recipe apps (G14).** A recipe's "apps to use" is guidance only. It could be enforced by limiting the agent's tools to those apps while the recipe is in use.
12. **Email answer links (G37).** A reminder email's link can only decline; approving needs sign-in. Consider approve-by-link with a short-lived step-up.
13. **Watch sources.** Watches only look at MCP "When something new arrives" checks. API-service triggers and webhooks could feed watches too.
14. **Mac setup.** Telegram needs `JIZZA_TELEGRAM_BOT_TOKEN` in `logs/start-backend.sh`, from a bot made with @BotFather.
