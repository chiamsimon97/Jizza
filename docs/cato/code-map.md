# 04 — Jizza code map for Cato and Agent Structures

Written from `release/M3_0_0` at commit **3db407ae** (4 Dec 2026). The repository wins where this differs. The web UI was restructured recently by another agent: trust the code over older handoffs (Vita's 04, Kai's notes).

## 1. Agents
- Built-in team: `jizza-platform/platform-usecases/src/main/java/com/jizza/platform/usecase/agent/AgentTeamUseCase.java`. Cato already exists: key `professional`, name "Cato", domain `professional`, area "Work: calendar, meetings, email drafts, documents, deadlines." Seeded per user on registration (`provision`, idempotent: existing accounts keep their agent row, so a prompt/area change needs an update path for existing rows; check how Vita's prompt change reached existing users).
- Domain lists that already include `professional`: `CustomAgentUseCase.SHARED_DOMAINS`, `MemoryScopes.BUILT_IN_DOMAINS`, `AgentProposalToolProvider`, `AutonomyDefaultsUseCase` (line ~73), `McpCatalog.CATEGORIES`, V14 migration area text.
- Client agent visuals: `jizza-client/src/components/brand/AgentLogo.tsx` (Cato logo), `components/agents/agentParts.tsx` (`professional` labelled "Work").
- Evals: `jizza-evals/` (`EvalWorld.java`, `EvalCasesTest.java`) run `AgentTeamUseCase.builtInTeam()`.

## 2. Chat memory learning
- `jizza-engine/engine-memory/src/main/java/com/jizza/engine/memory/learning/ConversationMemoryLearner.java`: after each turn (called from `engine-chat/.../turn/TurnRunner.java` ~line 368), async on a virtual thread; one cheap-model call (`memory:extract`); JSON facts with category/key/about/classification/confidence; `MemoryStore.remember(...)`. `OrgLearning` gate; `OrgContentScope` carried into the async run.
- `MemoryDraft` (engine-api `memory/MemoryDraft.java`) has a `data` JsonNode field; `MemorySource` enum = USER, AGENT, CONVERSATION, IMPORT, TOOL.
- Memory entity table: `memories` (`MemoryEntryEntity`), subjects via `memory_about`.
- Category-to-domain visibility: `jizza.memory.category-domains` in `jizza-app/src/main/resources/application.yml` (~line 280); `MemoryScopes.forAgent`.
- `OutputMemoryLearner` learns from tool/agent output (separate path; Fable: decide whether it should also use structures; spec rule 3 says connector output is never an automatic source).

## 3. Specialist routing
- `jizza-engine/engine-chat/src/main/java/com/jizza/engine/chat/thread/SpecialistRouter.java`: hardcoded finance + health wording in `PROMPT`, `HEALTH_COVER` added when `jizza.health.enabled`; candidates = user's lead agents whose key is in `ChatProperties.specialists.keys` (default `finance, health`, `engine-chat/.../config/ChatProperties.java` line ~30); skipped in threads, on workflow screens, over budget. Called from `TurnRunner` (~line 557). Test: `SpecialistRouterTest`.

## 4. Memory review
- `engine-memory/.../review/MemoryReviewService.java` (nightly 3 AM IST + Review now), `ProposalReader.java` (kinds merge, confirm, retire, update, lesson), `ReviewDossier.java`; REST `platform-api/.../rest/MemoryReviewController.java`; table via `MemoryReviewEntity` (V65).

## 5. Kai and Vita patterns to copy
- Switches: `jizza.finance.enabled` (`JIZZA_FINANCE_ENABLED`), `jizza.health.enabled` (`JIZZA_HEALTH_ENABLED`) in application.yml (~lines 381, 394). Status: `GET /api/finance/status` (`rest/FinanceController.java`), `GET /api/vita/status` (`rest/vita/VitaController.java`).
- Use cases: `platform-usecases/.../usecase/finance/*`, `.../usecase/vita/*` (subpackages config, documents, goals, profile, tools, …).
- Tool providers: `usecase/vita/tools/VitaToolProvider.java` (`vita_show_form`, `vita_open_screen`, `vita_extract_document`; ActionType map), `usecase/finance/tools/FinanceToolProvider.java` (`finance_show_form`).
- In-chat form cards: `jizza-client/src/jizza/KaiFormCard.tsx`, `VitaFormCard.tsx`, rendered from `jizza/Conversation.tsx`; tests `kaiForm.test.tsx`, `vitaForm.test.tsx`. Phase 0 should generalise these into one structure form card (keep Kai/Vita cards working).
- Chat live updates: `jizza-client/src/hooks/useWebSocket.ts` (the chip event in spec 3.4.5 should ride the existing socket).
- Document reading: `usecase/vita/documents/VitaDocumentUseCase.java`, `VitaExtractionService.java` (review-then-confirm), helpers `PrintedDate`, `PrintedNumber`.
- Mail pull pattern: `usecase/finance/sync/MailPullService.java`, `usecase/vita/documents/VitaMailPullService.java`.
- Config tables with defaults: `fin_config` (V50), `vita_config` (V66).
- Client areas: `jizza-client/src/vita/` (`HealthTab.tsx`, `useHealthEnabled.ts`, `nav.ts`, `screens/`), `jizza-client/src/portfolio/` (`PortfolioTab.tsx`, `usePortfolioEnabled.ts`). Pages: `jizza-client/src/pages/AreaPages.tsx` (`HealthPage`, `MoneyPage`, `useAreaSwitches` line ~78). Routes in `jizza-client/src/App.tsx` (`/health`, `/money` inside `PersonalOnly`). Menu: `components/layout/Sidebar.tsx` (areas join while switches are on) and `components/layout/navigation.ts` (`menuFor`).
- Help guides: `jizza-client/src/help/guides/`.

## 6. Migrations
- Folder `jizza-engine/engine-persistence/src/main/resources/db/migration/`. Last on `release/M3_0_0`: **V111__record_with_jizza.sql**. Kai V50–V64, Vita V66–V78, memory review V65, org blueprints from V100. Cato starts at **V112**; re-check before each phase.

## 7. Things to check (unclear from a read)
1. How an existing user's built-in agent prompt/area gets updated when `AgentTeamUseCase` text changes.
2. Whether a PDF/DOCX export path exists to reuse for CVs.
3. Which calendar connector tools exist (Google Calendar via MCP catalog in `usecase/mcp/McpCatalog.java`) and how a use case calls a connector tool on the user's behalf without the model.
4. Whether `vita_document` storage can be generalised for Cato documents.
5. Where the turn's tool calls can be read by the learner for the double-write check (spec 3.4.6).
