import { create } from 'zustand'
import { persist } from 'zustand/middleware'
import { chatApi } from '@/api/chat'
import { conversationsApi } from '@/api/conversations'
import { ApiError } from '@/lib/api'
import { useThemeStore, THEMES, type Theme } from '@/store/themeStore'
import type { AnsweredBy, TeamMember, AgentProposal, ChatSocketEvent, Contribution, JizzaForm, JobDto, JobEvent, JobStatus, MessageDto, ReplyFeedback, ReplyVersion, StartRunCard, WebSource, ThreadCard, UiAction, UserSteps, WorkflowPlan, KaiForm, OrgPostDraft } from '@/types'
import type { VitaForm } from '@/types/vita'
import type { CatoFormCardData } from '@/api/cato'
import type { StructureChip } from '@/api/structures'
import { FORM_PAGE, PAGES, canOpenPage } from './pages'
import { getCachedSnapshot } from '@/auth/useAuthorization'
import { useFormStore } from './formStore'
import { matchLocalIntent } from './localIntents'
import { applyStepConfig, currentContext, useContextStore } from './contextStore'
import type { Starter } from './commands'
import { splitAttachments } from './attachments'
import { viewerZone } from '@/api/activity'
import type { ChatChoice, Depth } from '@/api/aiModels'

export interface Step {
  label: string
  /** Where the user can follow up on it, such as the log of a run Jizza started. */
  href?: string
  hrefLabel?: string
}

export interface AssistantMessage {
  id: number
  /** 'event' is something that happened rather than something said: "You approved Kai's request". */
  role: 'user' | 'assistant' | 'event'
  text: string
  /** The message's id on the server, once known: what an edit of the user's message rewinds to. */
  serverId?: string
  /** On an event line: the approval it records, so its card in the reply above shows as answered. */
  notificationId?: string
  /** The job that answered (or is answering) this message; opens it in the Activity panel. */
  jobId?: string
  /** Text is still arriving. */
  streaming?: boolean
  /** What Jizza did on screen for this reply, shown as a trail under the message. */
  steps?: Step[]
  /** A question Jizza is waiting on, with one-tap answers, or several to tick when {@code multiple}. */
  question?: Question
  /** A workflow plan Jizza proposed, saved only if the user approves it. */
  plan?: WorkflowPlan
  /** A new agent or team Jizza drafted, created only if the user says so. */
  proposal?: AgentProposal
  /** Steps only the user can take, shown as cards with buttons. */
  userSteps?: UserSteps[]
  /** A saved workflow the person asked to run: the values to check, then Start. */
  startRun?: StartRunCard
  /** Portfolio forms Kai filled in, to check and save in the chat. */
  kaiForms?: KaiForm[]
  vitaForms?: VitaForm[]
  /** Work forms Cato filled in (pay, or a row to fill in), to check and save in the chat. */
  catoForms?: CatoFormCardData[]
  /** Facts from the user's message saved straight into an agent's record, each with Undo. */
  structureChips?: StructureChip[]
  /** Job cards for an organization's blueprint, to check and post in the chat. */
  orgPosts?: OrgPostDraft[]
  /** Runs this reply started or is about, followed live under it with their cards. */
  runs?: { runId: string; name: string }[]
  /** Specialists who worked on this reply, shown by their logos. */
  helpers?: { agentId: string; agentName: string }[]
  /** In a thread: the lead who wrote this reply, shown in place of Jizza. */
  lead?: { agentId: string; key: string; name: string }
  /** Jizza moved the request into a thread; the card opens it. */
  thread?: ThreadCard
  /** The lead passed the message back to the main chat; the card goes there. */
  handback?: { conversationId: string; reason?: string }
  error?: boolean
  stopped?: boolean
  /** Cut off by a restart: true offers Continue, 'continued' once it was. */
  interrupted?: boolean | 'continued'
  /** The answers "Try again" replaced, oldest first, to page back to. */
  versions?: ReplyVersion[]
  /** This answer came from the deeper model. */
  deep?: boolean
  /** The model that wrote this answer. */
  model?: AnsweredBy
  /** Specialists who worked on this reply, with the model each used and what it cost. */
  team?: TeamMember[]
  /** Web pages the reply searched, read or cited. */
  sources?: WebSource[]
  /** The user's thumbs up or down on this reply. */
  feedback?: ReplyFeedback
  /** When the server stored it; messages sent this session have none. */
  createdAt?: string
}

/** What a turn asks beyond its text: a deeper model, and the answers it replaces. */
export interface TurnExtras {
  depth?: Depth
  /** A model for this message only ("Ask another model"); the chat's own choice otherwise. */
  model?: string
  versions?: ReplyVersion[]
  /** The specialist an "@Name" picked to answer this message itself. */
  mention?: string
}

/** How many earlier answers a reply keeps, as the server does. */
export const MAX_VERSIONS = 5

export interface Question {
  text: string
  options: string[]
  /** Several answers can apply: they are ticked, then sent together. */
  multiple?: boolean
  /** Choices Jizza answers on the spot, by option, without a round trip (how to start on a step). */
  guided?: Record<string, string>
}

/** A job as the Activity panel shows it. */
export interface JobView {
  id: string
  title?: string
  summary?: string
  status: JobStatus
  startedAt: string
  finishedAt?: string
  events: JobEvent[]
  /** Events have been fetched (or streamed from the start) rather than only the summary. */
  loaded: boolean
}

/** Set by the router-aware runtime so actions can move the user around the app. */
let navigator: { go: (path: string) => void; currentPage: () => string | undefined } | null = null

export function bindNavigator(n: typeof navigator) {
  navigator = n
}

interface AssistantState {
  messages: AssistantMessage[]
  conversationId?: string
  incognito: boolean
  /** A turn is running. */
  thinking: boolean
  activeJobId?: string
  jobs: Record<string, JobView>
  jobOrder: string[]
  /** The job whose memory the Memory panel shows. */
  selectedJobId?: string
  expanded: Record<string, boolean>
  dockOpen: boolean
  voiceReplies: boolean
  /** The model and depth picked in the chat box for this chat; empty lets Jizza decide. */
  choice: ChatChoice
  /** Picks the chat's model or depth; saved on the chat so it sticks when it is opened again. */
  setChoice: (choice: ChatChoice) => void
  /** Keeps an earlier answer (by its place among the reply's versions): the chat continues from it. */
  keepVersion: (id: number, index: number) => Promise<boolean>
  /** Bumped whenever Jizza replies, so voice output and other listeners can react. */
  lastReplyId: number
  /** Bumped when the conversation list should refresh (a new conversation, a new title). */
  conversationsVersion: number
  /** The Workflows page's planner is open: messages go to Jizza as workflow planning. */
  plannerOpen: boolean
  /** Plans the user approved, by plan id, with the workflow each was saved as. */
  savedPlans: Record<string, string>

  /**
   * Threads for the chat about to start: chosen before its first message, when there is no
   * conversation yet to switch them on for.
   */
  threadsNext: boolean

  send: (text: string, extras?: TurnExtras) => Promise<void>
  /**
   * Asks again for the reply {@code id}: the message it answered is sent once more in its place,
   * and the replaced answer is kept as an earlier version. {@code deeper} uses the deeper model.
   */
  tryAgain: (id: number, deeper?: boolean, model?: string) => Promise<void>
  /**
   * Replaces the user's message {@code id} with {@code text}: it and everything after it are
   * removed (on the server too), then the new text is sent in its place.
   */
  edit: (id: number, text: string) => Promise<void>
  /** Thumbs up or down on a reply, with an optional reason; null takes it back. False when it did not save. */
  rate: (id: number, feedback: ReplyFeedback | null) => Promise<boolean>
  stop: () => Promise<void>
  applyEvent: (event: ChatSocketEvent) => void
  /** {@code threads} starts it with threads on; a plain chat otherwise. */
  newConversation: (threads?: boolean) => void
  setThreadsNext: (on: boolean) => void
  setIncognito: (on: boolean) => void
  setDockOpen: (open: boolean) => void
  setVoiceReplies: (on: boolean) => void
  selectJob: (jobId: string) => void
  toggleJob: (jobId: string) => void
  /** Selects a job and unfolds it, e.g. from a reply's "See how this was done". */
  openJob: (jobId: string) => void
  /** Lets the app tell Jizza about something the user just did, e.g. saving a form it drafted. */
  note: (text: string) => void
  setPlannerOpen: (open: boolean) => void
  /** Records an approved plan, and a line in the conversation saying it was saved. */
  planSaved: (planId: string, workflowId: string, name: string) => void
  /**
   * Starts a fresh conversation about one Builder step: opens the dock and offers the ways to
   * configure it. The step's context must already be pushed.
   */
  startStepSession: (stepLabel: string, stepName: string, starters: Starter[]) => void
  /** The user picked a guided choice: their pick, then Jizza's reply asking for what it needs. */
  guide: (option: string, reply: string) => void
  /** "/help" and the like: the user's command and Jizza's answer, without a round trip. */
  localReply: (command: string, reply: string) => void
}

let nextId = 1

const RECORDING_ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

/** Chat's "Open review" opens one recording's review; any other value is ignored. */
export function reviewQuery(payload: { page: string; review?: string }): string {
  return payload.page === 'recordings' && payload.review && RECORDING_ID.test(payload.review)
    ? `?review=${payload.review}` : ''
}

/** The Run history page with this run's execution log open. */
export function runLogPath(runId: string): string {
  return `/runs?run=${encodeURIComponent(runId)}`
}

function describe(action: UiAction): string {
  switch (action.type) {
    case 'navigate': return `Opened ${PAGES[action.payload.page]?.label ?? action.payload.page}`
    case 'open_form': return action.payload.form === 'new_workflow' ? 'Drafted a new workflow' : 'Drafted a new task'
    case 'set_theme': return `Switched to the ${action.payload.theme} theme`
    case 'ask_user': return 'Waiting for your answer'
    case 'propose_workflow': return 'Proposed a workflow plan'
    case 'propose_agent': return 'Drafted a new agent'
    case 'configure_step': return `Filled in ${action.payload.label ? `"${action.payload.label}"` : 'the step'}`
    case 'reused_workflow': return action.payload.followUp ? `About "${action.payload.name}"` : `Ran your saved workflow "${action.payload.name}"`
    case 'start_run': return `Ready to run "${action.payload.name}"`
    case 'thread_opened': return `Handed to ${action.payload.leadName}`
    case 'thread_handback': return 'Passed back to Jizza'
    case 'show_steps': return action.payload.title
    case 'finance_form': return 'Kai put a form in the chat'
    case 'vita_form': return 'Vita put a form in the chat'
    case 'cato_form': return 'Cato put a form in the chat'
    case 'org_job_draft': return `Drafted a job for ${action.payload.organization}`
    case 'structure_saved': return `Saved to ${action.payload.agentName}`
  }
}

/** Carries out Jizza's actions on the app, in order, and reports what was done. */
interface Executed {
  steps: Step[]
  question?: AssistantMessage['question']
  plan?: WorkflowPlan
  proposal?: AgentProposal
  thread?: ThreadCard
  handback?: AssistantMessage['handback']
  userSteps?: UserSteps[]
  startRun?: StartRunCard
  kaiForms?: KaiForm[]
  vitaForms?: VitaForm[]
  catoForms?: CatoFormCardData[]
  structureChips?: StructureChip[]
  /** Job cards for an organization's blueprint, to check and post in the chat. */
  orgPosts?: OrgPostDraft[]
  runs?: { runId: string; name: string }[]
}

export function execute(actions: UiAction[], run = true): Executed {
  const steps: Step[] = []
  let question: AssistantMessage['question']
  let plan: WorkflowPlan | undefined
  let proposal: AgentProposal | undefined
  let thread: ThreadCard | undefined
  let handback: AssistantMessage['handback']
  const userSteps: UserSteps[] = []
  const kaiForms: KaiForm[] = []
  const vitaForms: VitaForm[] = []
  const catoForms: CatoFormCardData[] = []
  const structureChips: StructureChip[] = []
  const orgPosts: OrgPostDraft[] = []
  let startRun: StartRunCard | undefined
  const runs: { runId: string; name: string }[] = []
  for (const action of actions) {
    switch (action.type) {
      case 'navigate': {
        const page = PAGES[action.payload.page]
        // Never open a page this role can't read or that isn't part of the active account.
        if (!page || !canOpenPage(action.payload.page, getCachedSnapshot())) continue
        if (run) navigator?.go(page.path + reviewQuery(action.payload))
        break
      }
      case 'open_form': {
        const form = action.payload.form as JizzaForm
        const page = PAGES[FORM_PAGE[form]]
        if (FORM_PAGE[form] && !canOpenPage(FORM_PAGE[form], getCachedSnapshot())) continue
        if (run) {
          if (page && navigator?.currentPage() !== FORM_PAGE[form]) navigator?.go(page.path)
          useFormStore.getState().open(form, action.payload.fields ?? {}, true)
        }
        break
      }
      case 'set_theme': {
        const theme = action.payload.theme as Theme
        if (!THEMES.some(t => t.id === theme)) continue
        if (run) useThemeStore.getState().setTheme(theme)
        break
      }
      case 'ask_user':
        question = {
          text: action.payload.question, options: action.payload.options ?? [],
          ...(action.payload.multiple && (action.payload.options?.length ?? 0) > 1 ? { multiple: true } : {}),
        }
        continue
      case 'configure_step': {
        const { stepId, config, label } = action.payload ?? {}
        if (!stepId || !config || typeof config !== 'object') continue
        // Only on the reply as it arrives: a reloaded conversation must not refill a step.
        if (run && !applyStepConfig(stepId, config, label)) {
          steps.push({ label: 'The step was closed, so its settings were not filled in' })
          continue
        }
        break
      }
      case 'propose_workflow':
        if (!action.payload?.planId || !Array.isArray(action.payload.steps)) continue
        plan = action.payload
        continue
      case 'propose_agent':
        if (!action.payload?.proposalId || !Array.isArray(action.payload.agents)) continue
        proposal = action.payload
        continue
      case 'thread_opened':
        if (!action.payload?.conversationId) continue
        thread = action.payload
        continue
      case 'thread_handback':
        if (!action.payload?.conversationId) continue
        handback = { conversationId: action.payload.conversationId, reason: action.payload.reason }
        continue
      case 'show_steps':
        if (!action.payload?.title || !Array.isArray(action.payload.steps) || action.payload.steps.length === 0) continue
        userSteps.push(action.payload)
        continue
      case 'finance_form':
        if (!action.payload?.id || !action.payload.form) continue
        kaiForms.push(action.payload)
        continue
      case 'vita_form':
        if (!action.payload?.id || !action.payload.form || !action.payload.personId) continue
        vitaForms.push(action.payload)
        continue
      case 'cato_form':
        if (!action.payload?.id || !action.payload.path || !Array.isArray(action.payload.fields)) continue
        catoForms.push(action.payload)
        continue
      case 'structure_saved':
        if (!action.payload?.token || !action.payload.agentName) continue
        structureChips.push(action.payload)
        continue
      case 'org_job_draft':
        if (!action.payload?.id || !action.payload.blueprintId || !action.payload.organizationId) continue
        orgPosts.push(action.payload)
        continue
      case 'start_run':
        if (!action.payload?.planId || !action.payload.workflowId || !Array.isArray(action.payload.fields)) continue
        startRun = action.payload
        continue
      case 'reused_workflow':
        // A follow-up about a run ("how is it going?") points at the run already shown above.
        if (action.payload?.runId && !action.payload.followUp && !runs.some(r => r.runId === action.payload.runId)) {
          runs.push({ runId: action.payload.runId, name: action.payload.name })
        }
        break
    }
    steps.push(action.type === 'reused_workflow' && action.payload?.runId
      ? { label: describe(action), href: runLogPath(action.payload.runId), hrefLabel: 'View run log' }
      : { label: describe(action) })
  }
  return {
    steps, question, plan, proposal, thread, handback, ...(userSteps.length ? { userSteps } : {}),
    ...(startRun ? { startRun } : {}), ...(runs.length ? { runs } : {}), ...(kaiForms.length ? { kaiForms } : {}), ...(vitaForms.length ? { vitaForms } : {}), ...(catoForms.length ? { catoForms } : {}),
    ...(structureChips.length ? { structureChips } : {}),
    ...(orgPosts.length ? { orgPosts } : {}),
  }
}

/** Origins of a job nobody typed in this conversation: it starts with a line or a moved message. */
const MOVED = new Set(['handoff', 'handback'])

const helpersOf = (contributors?: Contribution[]) =>
  (contributors ?? []).map(c => ({ agentId: c.agentId, agentName: c.agentName }))

/**
 * Events that reach the socket before the POST that started their job has returned are held here,
 * then replayed once the job is known. A fast turn can otherwise finish before the client learns
 * which job it is following.
 */
const early = new Map<string, ChatSocketEvent[]>()

function uuid(): string {
  return crypto.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`
}

function jobFromDto(dto: JobDto): JobView {
  return {
    id: dto.id, title: dto.title, summary: dto.summary, status: dto.status,
    startedAt: dto.startedAt, finishedAt: dto.finishedAt, events: dto.events ?? [], loaded: (dto.events ?? []).length > 0,
  }
}

/** Merges events by sequence number, so a replayed or duplicated event changes nothing. */
function mergeEvents(existing: JobEvent[], incoming: JobEvent[]): JobEvent[] {
  const bySeq = new Map(existing.map(e => [e.seq, e]))
  for (const e of incoming) if (e.type !== 'delta') bySeq.set(e.seq, e)
  return [...bySeq.values()].sort((a, b) => a.seq - b.seq)
}

/** How long a turn may go quiet before the client asks the server where it got to. */
const QUIET_MS = 12_000
let watchdog: ReturnType<typeof setTimeout> | undefined

export const useAssistantStore = create<AssistantState>()(
  persist(
    (set, get) => {
      const updateMessage = (jobId: string, fn: (m: AssistantMessage) => AssistantMessage) =>
        set(s => ({ messages: s.messages.map(m => (m.role === 'assistant' && m.jobId === jobId ? fn(m) : m)) }))

      const finish = (jobId: string, status: JobStatus, summary?: string) => {
        set(s => {
          const job = s.jobs[jobId]
          const jobs = job ? { ...s.jobs, [jobId]: { ...job, status, summary: summary ?? job.summary, finishedAt: new Date().toISOString() } } : s.jobs
          // A finished job folds down to its one-line summary; the chevron opens it again.
          return {
            jobs, expanded: { ...s.expanded, [jobId]: false },
            ...(s.activeJobId === jobId ? { activeJobId: undefined, thinking: false } : {}),
            conversationsVersion: s.conversationsVersion + 1,
          }
        })
        if (watchdog && get().activeJobId === undefined) clearTimeout(watchdog)
      }

      /** Asks the server for what this job did since the last event the client saw. */
      const catchUp = async (jobId: string) => {
        const known = get().jobs[jobId]
        const lastSeq = known?.events.reduce((max, e) => Math.max(max, e.seq), 0) ?? 0
        try {
          const dto = await chatApi.job(jobId, lastSeq)
          for (const e of dto.events) apply({ ...e, jobId, conversationId: dto.conversationId })
          if (dto.status === 'running') {
            if (dto.partialText) updateMessage(jobId, m => ({ ...m, text: dto.partialText ?? m.text }))
            arm(jobId)
          }
        } catch { /* the socket may still deliver; the next quiet period tries again */ }
      }

      const arm = (jobId: string) => {
        if (watchdog) clearTimeout(watchdog)
        watchdog = setTimeout(() => { if (get().activeJobId === jobId) void catchUp(jobId) }, QUIET_MS)
      }

      const apply = (e: ChatSocketEvent) => {
        const state = get()
        const job = state.jobs[e.jobId]
        if (!job) {
          // Only the conversation on screen is followed; anything else waits to be opened.
          if (e.conversationId && e.conversationId === state.conversationId && e.type === 'job.started') {
            const moved = MOVED.has(e.payload.origin)
            const continuation = e.payload.origin === 'continuation' || e.payload.origin === 'signal' || moved
            const parent: string | undefined = e.payload.noteData?.parentJobId
            set(s => ({
              jobs: {
                ...s.jobs,
                ...(parent && s.jobs[parent] ? { [parent]: { ...s.jobs[parent], status: 'completed' as JobStatus } } : {}),
                [e.jobId]: { id: e.jobId, title: e.payload.title, status: 'running', startedAt: e.at, events: [], loaded: true },
              },
              jobOrder: [...s.jobOrder, e.jobId],
              // Something happened that Jizza is now reporting on (an approval was answered, maybe
              // from the Notifications page): show what happened, then Jizza's reply streaming in.
              ...(continuation ? {
                messages: [...s.messages,
                  // A message moved here from the main chat or a thread is the user's own words.
                  moved
                    ? { id: nextId++, role: 'user' as const, text: e.payload.note ?? '', jobId: e.jobId, serverId: e.payload.userMessageId }
                    : { id: nextId++, role: 'event' as const, text: e.payload.note ?? '', jobId: e.jobId, notificationId: e.payload.noteData?.notificationId },
                  { id: nextId++, role: 'assistant' as const, text: '', streaming: true, jobId: e.jobId }],
                activeJobId: e.jobId, thinking: true, selectedJobId: e.jobId,
                expanded: { ...s.expanded, [e.jobId]: true },
              } : {}),
            }))
            if (continuation) arm(e.jobId)
          } else {
            const held = early.get(e.jobId) ?? []
            held.push(e)
            early.set(e.jobId, held.slice(-500))
            // Jobs from other conversations are never claimed; keep only the most recent few.
            while (early.size > 20) early.delete(early.keys().next().value as string)
            return
          }
        }
        if (e.jobId === state.activeJobId) arm(e.jobId)

        switch (e.type) {
          case 'job.started':
            // The user's message as the server stored it, so it can be edited.
            if (e.payload.userMessageId) {
              set(s => ({ messages: s.messages.map(m => (m.role === 'user' && m.jobId === e.jobId && !m.serverId ? { ...m, serverId: e.payload.userMessageId } : m)) }))
            }
            // And the reply's, so it can be rated.
            if (e.payload.assistantMessageId) {
              set(s => ({ messages: s.messages.map(m => (m.role === 'assistant' && m.jobId === e.jobId && !m.serverId ? { ...m, serverId: e.payload.assistantMessageId } : m)) }))
            }
            break
          case 'delta':
            updateMessage(e.jobId, m => ({ ...m, text: m.streaming ? m.text + (e.payload.text ?? '') : m.text }))
            return
          case 'conversation.titled':
            // The model named the conversation after its first exchange; the list shows it.
            set(s => ({ conversationsVersion: s.conversationsVersion + 1 }))
            break
          case 'segment.preamble':
            // What streamed so far was Jizza narrating before using tools; the answer comes next.
            updateMessage(e.jobId, m => ({ ...m, text: '' }))
            break
          case 'job.completed': {
            const actions = (e.payload.actions ?? []) as UiAction[]
            const { steps, question, plan, proposal, thread, handback, userSteps, startRun, runs, kaiForms, vitaForms, catoForms, structureChips, orgPosts } = execute(actions)
            const id = nextId++
            set(s => ({
              messages: s.messages.map(m => (m.role === 'assistant' && m.jobId === e.jobId
                ? { ...m, id, text: e.payload.text, streaming: false, steps, question, plan, proposal, thread, handback, userSteps, startRun, runs, kaiForms, vitaForms, catoForms, structureChips, orgPosts, lead: e.payload.lead ?? m.lead, helpers: helpersOf(e.payload.contributors), ...(e.payload.sources?.length ? { sources: e.payload.sources as WebSource[] } : {}), ...(e.payload.model?.ref ? { model: e.payload.model as AnsweredBy } : {}), ...(e.payload.team?.length ? { team: e.payload.team as TeamMember[] } : {}) }
                : m)),
              lastReplyId: id,
              // A new thread belongs in the list straight away.
              ...(thread ? { conversationsVersion: s.conversationsVersion + 1 } : {}),
            }))
            break
          }
          case 'message.actions': {
            // Cards added after the reply: facts from the user's message saved to an agent's
            // record (with Undo), or that agent's form to check and save.
            const added = execute((e.payload.actions ?? []) as UiAction[], false)
            updateMessage(e.jobId, m => ({
              ...m,
              ...(added.kaiForms ? { kaiForms: [...(m.kaiForms ?? []), ...added.kaiForms] } : {}),
              ...(added.vitaForms ? { vitaForms: [...(m.vitaForms ?? []), ...added.vitaForms] } : {}),
              ...(added.catoForms ? { catoForms: [...(m.catoForms ?? []), ...added.catoForms] } : {}),
              ...(added.structureChips ? { structureChips: [...(m.structureChips ?? []), ...added.structureChips] } : {}),
            }))
            break
          }
          case 'job.failed':
            updateMessage(e.jobId, m => ({ ...m, streaming: false, error: true, text: e.payload.detail ?? 'Something went wrong.' }))
            break
          case 'job.cancelled':
            updateMessage(e.jobId, m => ({ ...m, streaming: false, stopped: true, text: e.payload.text || '' }))
            break
        }

        set(s => {
          const current = s.jobs[e.jobId]
          if (!current) return s
          return { jobs: { ...s.jobs, [e.jobId]: { ...current, events: mergeEvents(current.events, [e]) } } }
        })

        if (e.type === 'job.completed') finish(e.jobId, (e.payload.status as JobStatus) ?? 'completed', e.payload.summary)
        if (e.type === 'job.failed') finish(e.jobId, 'failed')
        if (e.type === 'job.cancelled') finish(e.jobId, 'cancelled', e.payload.summary)
      }

      /**
       * Takes the conversation back to just before the user's message {@code id}: it and everything
       * after it go, on the server too. False when there is no such message.
       */
      const rewindFrom = async (id: number) => {
        const { messages, conversationId, incognito } = get()
        const i = messages.findIndex(m => m.id === id && m.role === 'user')
        if (i < 0) return false
        const target = messages[i]
        if (conversationId && !incognito && target.jobId) {
          const serverId = target.serverId ?? (await conversationsApi.messages(conversationId))
            .find(m => m.role === 'user' && m.jobId === target.jobId)?.id
          if (serverId) await conversationsApi.rewind(conversationId, serverId)
        }
        const gone = new Set(messages.slice(i).map(m => m.jobId).filter(Boolean))
        set(s => ({
          messages: s.messages.slice(0, s.messages.findIndex(m => m.id === id)),
          jobOrder: s.jobOrder.filter(j => !gone.has(j)),
          conversationsVersion: s.conversationsVersion + 1,
        }))
        return true
      }

      return {
        messages: [],
        conversationId: undefined,
        incognito: false,
        thinking: false,
        activeJobId: undefined,
        jobs: {},
        jobOrder: [],
        selectedJobId: undefined,
        expanded: {},
        dockOpen: false,
        voiceReplies: false,
        choice: {},
        lastReplyId: 0,
        conversationsVersion: 0,
        plannerOpen: false,
        savedPlans: {},
        threadsNext: false,

        send: async (raw, extras) => {
          const text = raw.trim()
          if (!text || get().thinking) return
          // Answering a question clears its choices so they can't be tapped twice.
          set(s => ({
            messages: [...s.messages.map(m => (m.question ? { ...m, question: undefined } : m)),
              { id: nextId++, role: 'user', text }],
          }))

          const ctx = currentContext(navigator?.currentPage(), get().plannerOpen)
          // Instant path: a plain command needs no round trip. Not while planning or working on
          // the Builder: there "create a workflow" is about what is open, not a request for a form.
          const local = ctx.kind === 'page' ? matchLocalIntent(text) : null
          if (local) {
            const { steps } = execute(local.actions)
            const id = nextId++
            set(s => ({ messages: [...s.messages, { id, role: 'assistant', text: local.reply, steps }], lastReplyId: id }))
            return
          }

          set({ thinking: true })
          const { incognito, threadsNext } = get()
          let { conversationId } = get()
          const clientMessageId = uuid()
          try {
            // A chat with threads on exists before its first message, so that message can open one.
            if (!incognito && !conversationId && threadsNext) {
              conversationId = (await conversationsApi.create({ threads: true })).id
              set({ conversationId, threadsNext: false })
            }
            const ref = await chatApi.send({
              message: text, clientMessageId,
              screen: ctx.screen,
              // The viewer's time zone rides along, so "tomorrow" in a request means their tomorrow.
              context: {
                ...(ctx.data ? (ctx.goal ? { ...ctx.data, goal: ctx.goal } : ctx.data) : {}), timeZone: viewerZone(),
                ...turnChoice(get().choice, extras),
                ...(extras?.versions?.length ? { versions: extras.versions } : {}),
                ...(extras?.mention ? { mention: extras.mention } : {}),
              },
              ...(incognito ? { incognito: true } : { conversationId }),
            })
            set(s => ({
              conversationId: incognito ? undefined : ref.conversationId,
              activeJobId: ref.jobId,
              selectedJobId: ref.jobId,
              jobs: { ...s.jobs, [ref.jobId]: s.jobs[ref.jobId] ?? { id: ref.jobId, title: splitAttachments(text).text || text, status: 'running', startedAt: new Date().toISOString(), events: [], loaded: true } },
              jobOrder: s.jobOrder.includes(ref.jobId) ? s.jobOrder : [...s.jobOrder, ref.jobId],
              expanded: { ...s.expanded, [ref.jobId]: true },
              messages: [
                ...s.messages.map((m, i) => (i === s.messages.length - 1 && m.role === 'user' ? { ...m, jobId: ref.jobId } : m)),
                { id: nextId++, role: 'assistant', text: '', streaming: true, jobId: ref.jobId,
                  ...(extras?.versions?.length ? { versions: extras.versions } : {}), ...(turnChoice(get().choice, extras).depth === 'deep' && turnChoice(get().choice, extras).model === 'auto' ? { deep: true } : {}) },
              ],
              conversationsVersion: s.conversationsVersion + 1,
            }))
            // A chat created by this message takes the picker's choice with it.
            if (!incognito && !conversationId && ref.conversationId) void saveChoice(ref.conversationId, get().choice)
            const held = early.get(ref.jobId) ?? []
            early.delete(ref.jobId)
            for (const e of held) apply(e)
            arm(ref.jobId)
          } catch (err) {
            const busy = err instanceof ApiError && err.status === 409
            const message = err instanceof Error ? err.message : 'Request failed'
            const id = nextId++
            set(s => ({
              thinking: false,
              messages: [...s.messages, {
                id, role: 'assistant', error: true,
                text: busy ? message : `I couldn't reach my reasoning engine (${message}). Simple commands like "open workflows" or "create a workflow" still work.`,
              }],
              lastReplyId: id,
            }))
          }
        },

        rate: async (id, feedback) => {
          const { messages, conversationId, incognito } = get()
          const reply = messages.find(m => m.id === id && m.role === 'assistant')
          if (!reply || !conversationId || incognito) return false
          const before = reply.feedback
          const put = (f: ReplyFeedback | undefined) =>
            set(s => ({ messages: s.messages.map(m => (m.id === id ? { ...m, feedback: f } : m)) }))
          put(feedback ?? undefined)
          try {
            const serverId = reply.serverId ?? (reply.jobId ? (await conversationsApi.messages(conversationId))
              .find(m => m.role === 'assistant' && (m.jobId ?? m.metadata?.jobId) === reply.jobId)?.id : undefined)
            if (!serverId) throw new Error('This reply is not saved yet')
            await conversationsApi.feedback(conversationId, serverId, feedback?.rating ?? 'none', feedback?.reason)
            return true
          } catch {
            put(before)
            return false
          }
        },

        edit: async (id, raw) => {
          const text = raw.trim()
          if (!text || get().thinking) return
          if (await rewindFrom(id)) await get().send(text)
        },

        tryAgain: async (id, deeper, model) => {
          const { messages, thinking } = get()
          if (thinking) return
          const i = messages.findIndex(m => m.id === id && m.role === 'assistant')
          const asked = [...messages.slice(0, Math.max(i, 0))].reverse().find(m => m.role === 'user')
          if (i < 0 || !asked) return
          const reply = messages[i]
          // A reply that failed or said nothing is not worth paging back to.
          const replaced = reply.text && !reply.error
            ? [{ text: reply.text, ...(reply.deep ? { deep: true } : {}), ...(reply.model ? { model: reply.model } : {}) }] : []
          const versions = [...(reply.versions ?? []), ...replaced].slice(-MAX_VERSIONS)
          if (await rewindFrom(asked.id)) {
            await get().send(asked.text, { ...(deeper ? { depth: 'deep' as const } : {}), ...(model ? { model } : {}), versions })
          }
        },

        stop: async () => {
          const jobId = get().activeJobId
          if (!jobId) return
          try { await chatApi.cancel(jobId) } catch { /* it may have just finished */ }
        },

        applyEvent: apply,

        newConversation: (threads) => set({ messages: [], conversationId: undefined, jobs: {}, jobOrder: [], selectedJobId: undefined, expanded: {}, activeJobId: undefined, thinking: false, threadsNext: threads === true }),
        setThreadsNext: (on) => set({ threadsNext: on }),
        setIncognito: (on) => set({ incognito: on, messages: [], conversationId: undefined, jobs: {}, jobOrder: [], selectedJobId: undefined, expanded: {} }),
        setDockOpen: (open) => set({ dockOpen: open }),
        setVoiceReplies: (on) => set({ voiceReplies: on }),

        setChoice: (choice) => {
          set({ choice })
          const { conversationId, incognito } = get()
          if (conversationId && !incognito) void saveChoice(conversationId, choice)
        },

        keepVersion: async (id, index) => {
          const { messages, conversationId, incognito } = get()
          const reply = messages.find(m => m.id === id && m.role === 'assistant')
          const kept = reply?.versions?.[index]
          if (!reply || !kept) return false
          if (conversationId && !incognito) {
            try {
              const serverId = reply.serverId ?? (reply.jobId ? (await conversationsApi.messages(conversationId))
                .find(m => m.role === 'assistant' && (m.jobId ?? m.metadata?.jobId) === reply.jobId)?.id : undefined)
              if (!serverId) return false
              await conversationsApi.keep(conversationId, serverId, index)
            } catch {
              return false
            }
          }
          set(s => ({ messages: s.messages.map(m => (m.id === id ? keptAnswer(m, index) : m)) }))
          return true
        },

        selectJob: (jobId) => {
          set({ selectedJobId: jobId })
          void loadJob(jobId)
        },
        toggleJob: (jobId) => {
          set(s => ({ expanded: { ...s.expanded, [jobId]: !s.expanded[jobId] }, selectedJobId: jobId }))
          void loadJob(jobId)
        },

        openJob: (jobId) => {
          set(s => ({ expanded: { ...s.expanded, [jobId]: true }, selectedJobId: jobId }))
          void loadJob(jobId)
        },

        note: (text) => {
          const id = nextId++
          set(s => ({ messages: [...s.messages, { id, role: 'assistant', text }], lastReplyId: id }))
        },

        setPlannerOpen: (open) => set({ plannerOpen: open }),

        planSaved: (planId, workflowId, name) => set(s => ({
          savedPlans: { ...s.savedPlans, [planId]: workflowId },
          messages: [...s.messages, { id: nextId++, role: 'event', text: `You approved the plan. "${name}" is saved as a draft workflow.` }],
        })),

        startStepSession: (stepLabel, stepName, starters) => {
          // A step gets its own conversation, so an earlier chat doesn't leak into its settings.
          // The earlier one stays in the history.
          get().newConversation()
          const id = nextId++
          set({
            dockOpen: true,
            lastReplyId: id,
            messages: [{
              id, role: 'assistant',
              text: `I'm on your ${stepLabel} step, "${stepName}". I'll fill in its settings for you to review; nothing is saved until you press Save. How would you like to set it up?`,
              question: {
                text: 'Choose a way to start, or just tell me what it should do.',
                options: starters.map(s => s.label),
                guided: Object.fromEntries(starters.map(s => [s.label, s.reply])),
              },
            }],
          })
        },

        guide: (option, reply) => {
          const id = nextId++
          set(s => ({
            messages: [...s.messages.map(m => (m.question ? { ...m, question: undefined } : m)),
              { id: nextId++, role: 'user', text: option }, { id, role: 'assistant', text: reply }],
            lastReplyId: id,
          }))
          // Jizza keeps the choice in mind for the rest of this step's conversation.
          const { stack, update } = useContextStore.getState()
          const top = stack[stack.length - 1]
          if (top?.ctx.kind === 'step') update(top.token, { ...top.ctx, goal: option })
        },

        localReply: (command, reply) => {
          const id = nextId++
          set(s => ({ messages: [...s.messages, { id: nextId++, role: 'user', text: command }, { id, role: 'assistant', text: reply }], lastReplyId: id }))
        },
      }
    },
    {
      name: 'jizza-assistant',
      // The conversation lives on the server; locally keep only where we were and preferences.
      partialize: (s) => ({ conversationId: s.conversationId, voiceReplies: s.voiceReplies, savedPlans: s.savedPlans }),
    },
  ),
)

/** Fetches a finished job's timeline the first time it is opened. */
export async function loadJob(jobId: string) {
  const job = useAssistantStore.getState().jobs[jobId]
  if (!job || job.loaded) return
  try {
    const dto = await chatApi.job(jobId, 0)
    useAssistantStore.setState(s => ({
      jobs: { ...s.jobs, [jobId]: { ...jobFromDto(dto), events: mergeEvents(s.jobs[jobId]?.events ?? [], dto.events), loaded: true } },
    }))
  } catch { /* leave the summary; opening it again retries */ }
}

function messageFromDto(m: MessageDto): AssistantMessage {
  if (m.role === 'event') {
    return { id: nextId++, role: 'event', text: m.content, jobId: m.jobId, notificationId: m.metadata?.notificationId, createdAt: m.createdAt }
  }
  const actions = m.metadata?.actions ?? []
  const { steps, question, plan, proposal, thread, handback, userSteps, startRun, runs, kaiForms, vitaForms, catoForms, structureChips, orgPosts } = execute(actions, false)
  return {
    id: nextId++,
    role: m.role === 'user' ? 'user' : 'assistant',
    text: m.content,
    serverId: m.id,
    ...(m.metadata?.feedback ? { feedback: m.metadata.feedback } : {}),
    jobId: m.jobId ?? m.metadata?.jobId,
    streaming: m.status === 'streaming',
    error: m.status === 'failed',
    ...(m.status === 'failed' && m.metadata?.interrupted ? { interrupted: m.metadata.interrupted } : {}),
    stopped: m.status === 'cancelled',
    steps: steps.length ? steps : undefined,
    question,
    plan,
    proposal,
    thread,
    handback,
    userSteps,
    startRun,
    runs,
    kaiForms,
    vitaForms,
    catoForms,
    structureChips,
    orgPosts,
    lead: m.metadata?.lead,
    helpers: m.metadata?.contributors?.length ? helpersOf(m.metadata.contributors) : undefined,
    ...(m.metadata?.versions?.length ? { versions: m.metadata.versions } : {}),
    ...(m.metadata?.deep ? { deep: true } : {}),
    ...(m.metadata?.model?.ref ? { model: m.metadata.model } : {}),
    ...(m.metadata?.team?.length ? { team: m.metadata.team } : {}),
    ...(m.metadata?.sources?.length ? { sources: m.metadata.sources } : {}),
    createdAt: m.createdAt,
  }
}

/** Fills in the current conversation and its jobs after a reload or when it is opened from the list. */
export async function loadHistory() {
  const { conversationId, messages } = useAssistantStore.getState()
  if (!conversationId || messages.length > 0) return
  try {
    const [rows, jobs, choice] = await Promise.all([
      conversationsApi.messages(conversationId), conversationsApi.jobs(conversationId),
      Promise.resolve().then(() => conversationsApi.choice(conversationId)).catch(() => null),
    ])
    if (useAssistantStore.getState().conversationId !== conversationId) return
    if (choice) useAssistantStore.setState({ choice: { model: choice.model ?? undefined, depth: choice.depth ?? undefined } })
    const running = jobs.find(j => j.status === 'running')
    useAssistantStore.setState(s => (s.messages.length > 0 ? s : {
      messages: rows.map(messageFromDto),
      jobs: Object.fromEntries(jobs.map(j => [j.id, jobFromDto(j)])),
      jobOrder: jobs.map(j => j.id),
      expanded: running ? { [running.id]: true } : {},
      selectedJobId: running?.id ?? jobs[jobs.length - 1]?.id,
      activeJobId: running?.id,
      thinking: !!running,
    }))
    const selected = useAssistantStore.getState().selectedJobId
    if (selected) void loadJob(selected)
    if (running) void catchUpRunning(running.id)
  } catch {
    // The conversation may be gone; start fresh rather than show an error.
    useAssistantStore.setState({ conversationId: undefined })
  }
}

/** A turn that was running when the page reloaded: pick up where it is. */
async function catchUpRunning(jobId: string) {
  try {
    const dto = await chatApi.job(jobId, 0)
    const apply = useAssistantStore.getState().applyEvent
    if (dto.partialText) {
      useAssistantStore.setState(s => ({ messages: s.messages.map(m => (m.role === 'assistant' && m.jobId === jobId ? { ...m, text: dto.partialText ?? '' } : m)) }))
    }
    for (const e of dto.events) apply({ ...e, jobId, conversationId: dto.conversationId })
  } catch { /* the socket will deliver the rest */ }
}

/** Opens a conversation from the list. */
export function resumeConversation(conversationId: string) {
  useAssistantStore.setState({ conversationId, messages: [], incognito: false, jobs: {}, jobOrder: [], selectedJobId: undefined, expanded: {}, activeJobId: undefined, thinking: false, threadsNext: false })
  void loadHistory()
}

/**
 * What the chat box's model and depth add to a turn; a one-off model (Ask another model) wins over
 * the chat's. Both always go, "auto" and "normal" included, so the server never falls back on an
 * older choice saved on the chat.
 */
export function turnChoice(choice: ChatChoice, extras?: TurnExtras): { model: string; depth: Depth } {
  return {
    model: extras?.model || choice.model || 'auto',
    depth: extras?.depth ?? choice.depth ?? 'normal',
  }
}

async function saveChoice(conversationId: string, choice: ChatChoice) {
  try {
    await conversationsApi.setChoice(conversationId, { model: choice.model ?? null, depth: choice.depth ?? null })
  } catch { /* the picker still applies to the messages sent from here */ }
}

/** The reply after keeping its earlier version {@code index}: the shown answer swaps places with it, as the server does. */
export function keptAnswer(m: AssistantMessage, index: number): AssistantMessage {
  const versions = m.versions ?? []
  const kept = versions[index]
  if (!kept) return m
  const replaced = { text: m.text, ...(m.deep ? { deep: true } : {}), ...(m.model ? { model: m.model } : {}) }
  const { deep: _deep, model: _model, sources: _sources, team: _team, ...rest } = m
  return {
    ...rest,
    text: kept.text,
    versions: [...versions.filter((_, i) => i !== index), replaced],
    ...(kept.deep ? { deep: true } : {}),
    ...(kept.model ? { model: kept.model } : {}),
  }
}
