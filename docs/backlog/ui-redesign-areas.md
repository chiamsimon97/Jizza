# Backlog: redesign Health, Money and Work

Chiam asked on 11 Dec 2026 to leave this for later. It is the last part of the web app redesign (canvas https://claude.ai/artifact/KbLEtvBA62pSPUxSP9QGxw, review https://claude.ai/artifact/UYUzbDjyRhEk8qCbk3Sscp). Everything else from the review is merged into release/M4_0_0 (PRs #246, #247, #254 and the small-items PR).

## Why

The three area pages (`/health` with Vita, `/money` with Kai, `/career` with Cato) still use the look from before the redesign:

- A small icon tile and a 20 px title (`AreaHeader` in `jizza-client/src/pages/AreaPages.tsx`), unlike every other page, which uses `PageHeader` with a big title.
- The first-visit intro (`vita/intro.tsx`, `portfolio/intro.tsx`, the Work intro) is a 575 px card in the middle of an empty page.
- Inside, each area has its own tabs, cards and tables (41 Vita screens in `jizza-client/src/vita/screens`, 34 portfolio screens in `jizza-client/src/portfolio/screens`, and the Work record). They don't use the shared blocks from the redesign (`jizza-client/src/components/ui/blocks.tsx`: number tiles, side panel, card lists).
- Money's pages are capped at `max-w-7xl`, so wide screens have empty sides.

## Plan

Do one area per PR, Money first (the most screens), then Health, then Work. Keep all business logic and APIs as they are: only the look and the words change.

1. **Shared area shell.** Replace `AreaHeader` with `PageHeader` (big title, "Looked after by Kai" as a badge, actions on the right). Put the area's own tabs under it in the same underline style as People and Jobs. Use full width (`.page`, no `max-w-7xl`).
2. **Area home as a dashboard, like Home.** Four number tiles across the top (Money: net worth, this month's spending, goals on track, things to look at. Health: readings due, medicines today, checks due, open notes. Work: open applications, certificates expiring, skills, last update). Under them, a "Needs you" list from that agent, then the main lists, with a side panel for the selected item.
3. **First visit.** Replace the centred intro card with a full-width "Get started" strip of 3 or 4 steps (add a reading, import a statement, add a job), each with one button. "What's here" still reopens the slides.
4. **Lists and forms.** Move tables to the card-list and side-panel pattern used on Jobs and Blueprints. Use the styled dropdowns and segmented controls in place of native selects. Forms open in the side panel, not as a new page, where they are short.
5. **Words pass.** Plain words, no internal terms. For example, "Your money" on an Individual account and "Your family's money" only on a Family account. Check every empty state and button against the brief.
6. **Phone width.** Check each area at 390 px: tabs scroll and don't clip, the side panel drops under the list, and the floating Jizza button covers nothing.

## How to check

- Run the container test server with `JIZZA_HEALTH_ENABLED`, `JIZZA_FINANCE_ENABLED` and `JIZZA_PROFESSIONAL_ENABLED` set to true. Without them the areas show "isn't turned on here". Screenshot each area empty, and again with sample data (`portfolio/sample.ts` and the Vita test fixtures).
- Area tests: `npx vitest run src/vita src/portfolio src/pages/AreaPages`. Expect the copy assertions to change along with the words.

## Size

About 3 PRs, all client only, with no migration expected.
