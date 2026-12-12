import type { VitaForm } from './vita'
// ── Auth ──────────────────────────────────────────────────────────────────────
export interface LoginResult {
  mfaRequired: boolean
  mfaToken?: string
  userId?: string
  /** Signed in, but two-step sign-in has to be set up before anything else works. */
  enrollmentRequired?: boolean
}

export interface SecurityStatus {
  userId: string
  email: string
  mfaEnabled: boolean
  mfaEnabledAt?: string
  /** This Jizza requires two-step sign-in for every account. */
  mfaRequired: boolean
  /** This session can only reach the two-step setup until it is finished. */
  enrollmentRequired: boolean
  recoveryCodesRemaining: number
  /** The person confirmed their email address. Until then invitations sent to it do not reach them. */
  emailVerified?: boolean
}

export interface MfaSetup {
  secret: string
  provisioningUri: string
}

export interface SessionDto {
  id: string
  device?: string
  ip?: string
  issuedAt: string
  idleExpiresAt: string
  absoluteExpiresAt: string
  revoked: boolean
  current: boolean
}

// ── Agents ────────────────────────────────────────────────────────────────────
export type AgentStatus = 'draft' | 'active' | 'archived'

export interface AgentAvatarDto {
  style?: string
  colour?: string
}

export interface AgentDto {
  id: string
  key: string
  name: string
  domain?: string
  enabled: boolean
  orchestrator: boolean
  /** Made by the user rather than given to every account. */
  custom?: boolean
  /** "When to use me": what its manager reads when choosing who to ask. */
  description?: string | null
  /** Its instructions. */
  systemPrompt?: string
  /** draft, active or archived; a paused agent is active with enabled false. */
  status?: AgentStatus
  modelTier?: 'standard' | 'deep'
  memoryDomains?: string[]
  avatar?: AgentAvatarDto | null
  monthlyCostLimit?: number | null
  /** Who it reports to; null only for Jizza. */
  parentAgentId?: string | null
  responsibilities?: string[]
  handsOffTo?: string | null
  memoryFromManager?: boolean
  originTemplateId?: string | null
  originTemplateVersion?: number | null
}

export type ToolKind = 'GENERATED_TOOL' | 'SERVICE_ACTION' | 'SKILL' | 'KNOWLEDGE'

export interface AgentToolOption {
  type: ToolKind
  ref: string
  name: string
  description?: string | null
  source?: string | null
  actionType?: ActionType | null
  workspaceId?: string
}

export interface AgentGrant { type: ToolKind; ref: string }

/** One agent as a template or a proposal describes it, before it exists. */
export interface AgentBlueprint {
  ref?: string | null
  name: string
  description?: string | null
  instructions?: string | null
  avatar?: AgentAvatarDto | null
  modelTier?: 'standard' | 'deep'
  reportsTo?: string | null
  responsibilities?: string[]
  handsOffTo?: string | null
  memoryDomains?: string[]
  tools?: AgentGrant[]
  toolHints?: string[]
  modes?: Partial<Record<ActionType, GuardrailMode>>
  locks?: ActionType[]
  /** On a proposal: where it would stop for the user, per kind of action. */
  stops?: Partial<Record<ActionType, GuardrailMode>>
}

export interface AgentGalleryItem {
  id: string
  /** agent, team, or team:<built-in key> for a team meant to go under that agent. */
  kind: string
  name: string
  description: string
  agents: AgentBlueprint[]
}

export interface OrgAgentTemplate {
  id: string
  workspaceId: string
  workspaceName?: string
  name: string
  description?: string | null
  status: 'draft' | 'published' | 'unpublished'
  version: number
  kind: 'agent' | 'team'
  agents: AgentBlueprint[]
}

export interface AgentTemplateUpdate {
  agentId: string
  agentName: string
  templateId: string
  templateName: string
  from: number
  to: number
}

export interface AgentRevisionDto {
  id: string
  agentId: string
  revision: number
  name: string
  description?: string | null
  systemPrompt: string
  modelTier: string
  changedByUserId?: string | null
  createdAt: string
}

export interface AgentDependent {
  kind: 'workflow' | 'task'
  id: string
  name: string
  status?: string
  ownedByAgent: boolean
}

export interface ArchiveResult {
  agent: AgentDto
  reassigned: number
  reportsMoved: number
  reportsPaused: number
  dependents: AgentDependent[]
}

export interface TeamNode {
  agent: AgentDto
  depth: number
  reports: TeamNode[]
}

export interface TeamStep {
  fromAgentId?: string
  fromName: string
  toAgentId?: string
  toName: string
  depth: number
  task?: string
  answer?: string | null
  failed: boolean
  tokens: number
}

export interface HeldCall {
  agentId: string
  agentName: string
  tool: string
  wouldDo: string
  reason: string
}

export interface AgentTrial {
  answer?: string | null
  error?: string | null
  toolsUsed: string[]
  wouldHaveDone: HeldCall[]
  team: TeamStep[]
  tokens: number
}

export interface ModeLine {
  actionType: ActionType
  rule: GuardrailMode
  ceiling?: GuardrailMode | null
  ceilingFrom?: string | null
}

/** What the agent form sends to create an agent. */
export interface AgentCreate {
  name: string
  description?: string
  instructions: string
  modelTier?: 'standard' | 'deep'
  memoryDomains?: string[]
  avatar?: AgentAvatarDto
  monthlyCostLimit?: number | null
  parentAgentId?: string | null
  responsibilities?: string[]
  handsOffTo?: string
  memoryFromManager?: boolean
  status?: 'active' | 'draft'
  tools?: AgentGrant[]
  modes?: Partial<Record<ActionType, GuardrailMode>>
  locks?: ActionType[]
}

export interface AgentEdit {
  name?: string
  enabled?: boolean
  description?: string
  instructions?: string
  modelTier?: 'standard' | 'deep'
  memoryDomains?: string[]
  avatar?: AgentAvatarDto
  monthlyCostLimit?: number | null
  clearMonthlyCostLimit?: boolean
  responsibilities?: string[]
  handsOffTo?: string
  memoryFromManager?: boolean
}

// ── Agent memory ──────────────────────────────────────────────────────────────
export interface MemoryNote {
  id: string
  title: string
  content?: string
  classification?: 'NONE' | 'PII' | 'HEALTH' | 'FINANCIAL'
  /** Kept from every agent; title and content are hidden until the user reveals it. */
  restricted?: boolean
  createdAt?: string
  updatedAt?: string
}

export interface MemoryFile {
  id: string
  agentId: string
  filename: string
  contentType: string
  sizeBytes: number
  /** How much text the agent can search in this file; 0 means it holds the file but can't read it. */
  readableChars: number
  createdAt: string
}

// ── Memory Cosmos ─────────────────────────────────────────────────────────────
export type BodyType = 'SUN' | 'AGENT' | 'SUBJECT' | 'NOTES' | 'FILE' | 'CONNECTOR' | 'WORKFLOW' | 'SKILL'
export type MemoryCategory =
  'PROFILE' | 'PREFERENCE' | 'RELATIONSHIP' | 'FINANCE' | 'HEALTH' | 'PROFESSIONAL' | 'PROJECT' | 'TASK' | 'GENERAL' | 'INSTRUCTION'
export type MemoryStatus = 'ACTIVE' | 'PENDING' | 'SUPERSEDED' | 'RETIRED'
export type Classification = 'NONE' | 'PII' | 'HEALTH' | 'FINANCIAL'
export type ItemKind = 'fact' | 'note'
/** The Cosmos speaks in lower case: a fact's category, or "note" for an agent's note. */
export type NodeCategory = Lowercase<MemoryCategory> | 'note'
export type NodeStatus = 'active' | 'pending' | 'superseded' | 'retired'
export type NodeClassification = 'none' | 'pii' | 'health' | 'financial'

export interface CelestialBody {
  bodyId: string
  type: BodyType
  parentBodyId: string | null
  label: string
  agentKey: string
  tier: number
  memoryCount: number
  sharedCount: number
  lastActivityAt: string | null
  meta: Record<string, unknown> | null
}

export interface BodyLink { fromBodyId: string; toBodyId: string; kind: string }

export interface CosmosSnapshot { bodies: CelestialBody[]; links: BodyLink[]; generatedAt: string }

export interface MemoryNode {
  itemKind: ItemKind
  id: string
  parentBodyId: string
  /** Null when the item is restricted and not yet revealed. */
  label: string | null
  agentKey: string
  category: NodeCategory | null
  classification: NodeClassification | null
  restricted: boolean
  redacted: boolean
  status: NodeStatus | null
  confirmed: boolean
  accessCount: number
  lastAccessedAt: string | null
  createdAt: string
  tetherBodyIds: string[]
}

export interface ItemPage { items: MemoryNode[]; nextCursor: string | null }

export interface MemorySearchHit { item: MemoryNode; bodyPath: string[]; snippet: string | null; score: number }

export interface PassportStamp {
  action: string
  actorType: string | null
  actorId: string | null
  actorLabel: string | null
  contextKind: string | null
  contextRef: string | null
  at: string
  note: string | null
}

export interface Passport {
  item: MemoryNode
  title: string | null
  content: string | null
  visibility: { everyAgent: boolean; domains: string[]; agents: { id: string; key: string; name: string }[] }
  origin: { kind: string; label: string | null; ref: string | null; conversationId: string | null; fileId: string | null; agentId: string | null }
  stamps: PassportStamp[]
  nextCursor: string | null
}

export interface MemorySearchFilters {
  agentIds?: string[]
  categories?: NodeCategory[]
  classification?: NodeClassification
  status?: NodeStatus
  from?: string
  to?: string
}

export interface MemoryRealtimeEvent {
  kind: 'MEMORY_CREATED' | 'MEMORY_UPDATED' | 'MEMORY_FORGOTTEN' | 'VISIBILITY_CHANGED' | 'BODY_CHANGED'
  itemKind?: ItemKind
  itemId?: string
}

export interface AgentMemory {
  agent: { id: string; key: string; name: string; domain?: string }
  notes: MemoryNote[]
  files: MemoryFile[]
}

// ── Chat ──────────────────────────────────────────────────────────────────────
export interface AssistantReply {
  conversationId?: string
  messageId?: string
  text: string
  contributors: Contribution[]
  actions?: UiAction[]
}

/** A step Jizza asks the app to take alongside its reply. */
export type UiAction =
  | { type: 'navigate'; payload: { page: string; reason?: string; review?: string } }
  | { type: 'open_form'; payload: { form: JizzaForm; fields?: Record<string, unknown> } }
  | { type: 'ask_user'; payload: { question: string; options?: string[]; multiple?: boolean } }
  | { type: 'set_theme'; payload: { theme: string } }
  | { type: 'propose_workflow'; payload: WorkflowPlan }
  | { type: 'propose_agent'; payload: AgentProposal }
  /** Settings for the Builder step Jizza was opened on; they land in its panel unsaved. */
  | { type: 'configure_step'; payload: { stepId: string; label?: string; config: Record<string, unknown>; summary?: string } }
  /** Jizza ran one of the user's saved workflows instead of building a new one. */
  | { type: 'reused_workflow'; payload: { workflowId: string; name: string; runId: string; status: string; followUp?: boolean } }
  /** The person asked in their own words to run a saved workflow: the values Jizza read, to check and start. */
  | { type: 'start_run'; payload: StartRunCard }
  /** Jizza moved a topic into a thread led by a specialist, or passed a message to an open one. */
  | { type: 'thread_opened'; payload: ThreadCard }
  /** A thread's lead passed a message that does not belong there back to the main chat. */
  | { type: 'thread_handback'; payload: { conversationId: string; threadId: string; reason?: string } }
  /** Steps only the user can take, with buttons: open a sign-in page, then carry on. */
  | { type: 'show_steps'; payload: UserSteps }
  /** A short Portfolio form Kai filled in, to check and save right in the chat. */
  | { type: 'finance_form'; payload: KaiForm }
  /** A short Health form Vita filled in, to check and save right in the chat. */
  | { type: 'vita_form'; payload: VitaForm }
  /** A Work form Cato filled in (pay, or a row the user wanted to fill in), to check and save in the chat. */
  | { type: 'cato_form'; payload: import('@/api/cato').CatoFormCardData }
  /** A filled-in "post a job" card for an organization's blueprint: nothing exists until the person presses Post. */
  | { type: 'org_job_draft'; payload: OrgPostDraft }
  /** A fact from chat saved straight into an agent's record (Kai, Vita, Cato), with Undo. */
  | { type: 'structure_saved'; payload: import('@/api/structures').StructureChip }

/** A job card Jizza filled in for the person to check and post themselves. */
export interface OrgPostDraft {
  id: string
  organizationId: string
  organization: string
  blueprintId: string
  blueprint: string
  title: string
  brief?: string
  priority?: string
  wantedBy?: string | null
  allowConfidential?: boolean
  startForm: { key: string; label: string; type: string; required: boolean; choices?: string[] }[]
  startValues: Record<string, unknown>
  seats: { id: string; label: string }[]
  units: { id: string; name: string }[]
  leftOut: string[]
}

export type KaiFormKind = 'goal' | 'loan' | 'money_lent' | 'policy' | 'asset' | 'account'

/** A Portfolio form Kai put in the chat with what the person told it; saved only by them. */
export interface KaiForm {
  id: string
  form: KaiFormKind
  title?: string
  intro?: string
  values?: Record<string, unknown>
}

/** One input on a start card, with the value Jizza read from the message (if any). */
export interface StartRunField {
  name: string
  label: string
  type: 'text' | 'number' | 'boolean' | 'date' | 'datetime' | 'list' | 'map' | 'file' | 'any'
  required: boolean
  /** 'atStep': asked on the step's own card while the run is going. */
  ask?: string
  group?: string
  description?: string
  format?: string
  patternHint?: string
  options?: string[]
  /** A list of rows: each row's keys, with their own choices. */
  columns?: { key?: string; name?: string; label?: string; type?: string; required?: boolean; options?: string[] }[]
  default?: unknown
  value?: unknown
  /** Why the value read from the message does not fit, to correct before starting. */
  problem?: string
}

/** The card Jizza shows when the person asks to run a saved workflow; nothing runs until Start. */
export interface StartRunCard {
  planId: string
  workflowId: string
  name: string
  summary?: string
  fields: StartRunField[]
  needsBrowser?: boolean
  browsers?: { id: string; name: string; online: boolean; state?: string }[]
  browserId?: string
  /** The first step that can't be undone (pay, place order), by its name. */
  cannotBeUndone?: string
  /** Set once Start was pressed: the run it started. */
  runId?: string
  startedAt?: string
  dismissed?: boolean
}

/** A card of steps for the user, from an agent or from a sign-in link a tool returned. */
export interface UserSteps {
  title: string
  intro?: string
  source?: 'agent' | 'auto'
  steps: UserStep[]
}

export interface UserStep {
  label: string
  detail?: string
  /**
   * A link opens in a new tab; a reply sends its text as the user's message; a page opens a page of
   * the app, such as a connector's, to sign in to it again.
   */
  button?: { kind: 'link'; label: string; url: string } | { kind: 'reply'; label: string; text: string }
    | { kind: 'page'; label: string; path: string }
}

/** A thread as the card on Jizza's reply shows it. */
export interface ThreadCard {
  conversationId: string
  title: string
  topic?: string
  leadKey: string
  leadName: string
  leadId?: string
  /** An open thread took the message, rather than a new one. */
  resumed?: boolean
}

/** The agent leading a thread: who answers there. */
export interface AgentRef {
  id: string
  key: string
  name: string
}

/** A fact Jizza learned from what was said in one conversation; in a thread, part of its own memory. */
export interface LearnedFact {
  id: string
  content: string
  category: string
  /** The user confirmed it, rather than Jizza inferring it. */
  confirmed: boolean
  createdAt: string
}

/** A thread's learning file: what it is for and what it has learned, as Markdown. */
export interface ThreadGuide {
  conversationId: string
  title?: string
  topic?: string
  lead?: AgentRef
  markdown?: string
  updatedAt?: string
  /** 'user' once the user edited it by hand. */
  source?: 'jizza' | 'user'
}

/** A new agent, or a team, Jizza drafted; it exists only once the user creates it. */
export interface AgentProposal {
  proposalId: string
  parentAgentId: string
  parentAgentName: string
  summary?: string
  agents: AgentBlueprint[]
}

/** A workflow Jizza planned with the specialists, waiting for the user's approval before it is saved. */
export interface WorkflowPlan {
  planId: string
  name: string
  description?: string
  steps: WorkflowPlanStep[]
  /** Defaults Jizza picked that the user didn't state. */
  assumptions?: string[]
  /** Set when Jizza offers to keep a job it just did, so it can reuse it next time. */
  reuse?: ReuseProfile
}

/** What Jizza keeps about a saved workflow to recognise and reuse it. */
export interface ReuseProfile {
  /** When this workflow is the right one. */
  summary?: string
  examples?: string[]
  inputs?: { name: string; description?: string; required?: boolean }[]
  guardrails?: ReuseGuardrails
  learnedFrom?: { conversationId?: string; savedAt?: string }
}

export interface ReuseGuardrails {
  /** Jizza asks before each run it starts from a chat. */
  confirmBeforeRun: boolean
  /** A scheduled task doing this job may run it on its own. */
  allowScheduled: boolean
  maxRunsPerDay?: number
  rules?: string[]
}

/** A workflow in the library, as the server describes it. */
export interface LibraryEntry {
  workflowId: string
  name: string
  description?: string
  status: string
  version: number
  profile?: ReuseProfile
}

export interface WorkflowPlanStep {
  /** tool: makes a service call the chat made, exactly; agent: a specialist decides; ask: asks you. */
  kind: 'tool' | 'agent' | 'ask'
  instruction: string
  /** For a tool step: the service action, and what it is called with. */
  toolId?: string
  toolName?: string
  toolLabel?: string
  arguments?: Record<string, unknown>
  /** For a tool step: the inputs it reads, which each run is given. */
  inputs?: string[]
  why?: string
  agentId?: string
  agentKey?: string
  agentName?: string
  /** The step changes something outside Jizza (sends, creates, buys). */
  changesThings?: boolean
  /** What the agent's current rules would do when this step changes something. */
  approval?: 'auto' | 'ask' | 'never'
}

export type JizzaForm = 'new_workflow' | 'new_task'

export interface Contribution {
  agentId: string
  agentName: string
  summary: string
}

// ── Conversations ─────────────────────────────────────────────────────────────
export interface ConversationDto {
  id: string
  createdAt: string
  messages: MessageDto[]
}

/** A conversation as the conversation list shows it. */
/** Where a conversation stands; threads are grouped by it. */
export type ConversationStage = 'working' | 'waiting' | 'idle' | 'resolved'

export interface ConversationSummary {
  id: string
  title?: string
  preview?: string
  createdAt: string
  lastMessageAt?: string
  pinned: boolean
  archived: boolean
  messageCount: number
  /** 'thread' for a topic Jizza handed to a lead; 'main' for a chat with Jizza. */
  kind?: 'main' | 'thread'
  /** For a thread, the main chat it was opened from. */
  parentId?: string
  /** For a thread, the agent leading it. */
  lead?: AgentRef
  topic?: string
  /** For a main chat: the user turned threads on, so Jizza moves topics into specialist threads. */
  threadsEnabled?: boolean
  stage?: ConversationStage
  /** A scheduled task has run in this conversation. */
  scheduled?: boolean
}

export interface MessageDto {
  id: string
  role: 'user' | 'assistant' | 'event'
  content: string
  createdAt: string
  status?: 'streaming' | 'complete' | 'failed' | 'cancelled'
  jobId?: string
  /** What the reply looked like live: who helped and what it did on screen. */
  metadata?: {
    /** Cut off by a restart (G21): true offers Continue. */
    interrupted?: boolean | 'continued'
    contributors?: Contribution[]; actions?: UiAction[]; jobId?: string; notificationId?: string; parentJobId?: string; approved?: boolean
    /** A reply in a thread, written by its lead. */
    lead?: { agentId: string; key: string; name: string }
    /** The answers "Try again" replaced, oldest first; {@code deep} when the deeper model wrote it. */
    versions?: ReplyVersion[]
    /** The deeper model wrote this answer. */
    deep?: boolean
    /** Web pages the reply searched, read or cited. */
    sources?: WebSource[]
    /** The user's thumbs up or down on this reply. */
    feedback?: ReplyFeedback
    /** The model that wrote this answer. */
    model?: AnsweredBy
    /** Specialists who worked on the reply, with the model each used and its cost. */
    team?: TeamMember[]
  }
}

/** The model that wrote an answer; {@code ownKey} when it ran on the person's own provider key. */
export interface AnsweredBy {
  ref: string
  label: string
  ownKey?: boolean
}

/** One specialist who worked on a reply: what they were asked, which model, and what it cost. */
export interface TeamMember {
  name: string
  key?: string
  agentId?: string
  task?: string
  model: string
  ownKey?: boolean
  inputTokens?: number
  outputTokens?: number
  cost?: number
}

/** A thumbs up or down on a reply, and why if the user said. */
export interface ReplyFeedback {
  rating: 'up' | 'down'
  reason?: string
}

/** How replies were rated: each agent's thumbs, and the latest rated replies, newest first. */
export interface ReplyQuality {
  days: number
  agents: { agentId: string | null; key: string | null; name: string; up: number; down: number }[]
  recent: {
    conversationId: string; messageId: string; conversationTitle: string | null; agentKey: string | null
    agentName: string; rating: 'up' | 'down'; reason: string | null; excerpt: string; at: string | null
  }[]
}

/** A web page a reply drew on, shown as a chip under it. */
export interface WebSource {
  url: string
  title: string
}

/** An earlier answer to the same message, kept when the user asked Jizza to try again. */
export interface ReplyVersion {
  text: string
  /** Written by the deeper model ("Try again with a deeper model"). */
  deep?: boolean
  /** The model that wrote it. */
  model?: AnsweredBy
}

/** What Jizza remembers of a long chat's older messages, folded into a summary to keep turns small. */
export interface EarlierSummary {
  summary: string
  /** The summary covers the messages sent before this moment. */
  through: string
}

// ── Jobs (the Activity panel) ─────────────────────────────────────────────────
export type JobStatus = 'running' | 'awaiting_user' | 'completed' | 'failed' | 'cancelled'

export type JobEventType =
  | 'job.started' | 'job.completed' | 'job.failed' | 'job.cancelled'
  | 'delta' | 'segment.preamble'
  | 'agent.started' | 'agent.message'
  | 'tool.call' | 'tool.api'
  | 'memory.used' | 'memory.saved' | 'output' | 'web.sources'
  | 'approval.required' | 'ui.action' | 'conversation.titled' | 'sign_in.link'
  | 'message.actions' | 'outside.orders' | 'agent.loop_stopped'

export interface JobEvent {
  seq: number
  type: JobEventType
  agentId?: string
  agentName?: string
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  payload: Record<string, any>
  at: string
}

export interface JobDto {
  id: string
  conversationId?: string
  origin: string
  title?: string
  summary?: string
  status: JobStatus
  userMessageId?: string
  assistantMessageId?: string
  startedAt: string
  finishedAt?: string
  events: JobEvent[]
  partialText?: string
}

/** What sending a message returns: the job to follow. */
export interface TurnRef {
  jobId: string
  conversationId?: string
  userMessageId?: string
  assistantMessageId?: string
  incognito: boolean
}

/** One event as it arrives on /user/queue/chat. */
export interface ChatSocketEvent extends JobEvent {
  jobId: string
  conversationId?: string
}

// ── Notifications ─────────────────────────────────────────────────────────────
export type NotificationKind =
  | 'INFO'
  | 'PERMISSION_REQUEST'
  | 'WORKFLOW_REVIEW'
  | 'INSTRUCTION_REQUIRED'

/** UNREAD and READ are still open; the rest record how a request ended. */
export type NotificationStatus = 'UNREAD' | 'READ' | 'APPROVED' | 'DENIED' | 'SUBMITTED' | 'EXPIRED'

export type NotificationPriority = 'URGENT' | 'NORMAL' | 'LOW'

export interface NotificationDto {
  id: string
  kind: NotificationKind
  sourceAgentId?: string | null
  sourceAgentName?: string | null
  body?: string | null
  /** URGENT reaches the user straight away; LOW is never chased. */
  priority?: NotificationPriority
  context?: Record<string, unknown> | null
  taskId?: string | null
  workflowId?: string | null
  runId?: string | null
  status: NotificationStatus
  /** What the user wrote back to a question. */
  submittedInstruction?: string | null
  /** Why the user declined or asked for changes. */
  responseNote?: string | null
  expiresAt?: string | null
  escalationState?: string | null
  createdAt: string
  answeredAt?: string | null
  archivedAt?: string | null
  snoozedUntil?: string | null
}

/** The counts behind the sidebar badge and the inbox header. */
export interface NotificationSummary {
  needsYou: number
  urgent: number
  unread: number
}

// ── Tasks ─────────────────────────────────────────────────────────────────────
export interface TaskDto {
  id: string
  title: string
  agentId: string
  scheduleType: string
  cronOrRrule?: string
  runAt?: string
  nextRunAt?: string
  status: string
  /** Its agent writes down the steps it takes as a procedure for you to review. */
  repetitive: boolean
  /** The approved procedure it follows step by step, when it has one. */
  boundWorkflowId?: string
  boundVersion?: number
  agentName?: string
  timezone?: string
  lastRunAt?: string
  lastResult?: string
}

// ── Connections ───────────────────────────────────────────────────────────────
export interface ConnectionDto {
  id: string
  serviceName: string
  authScheme: string
  status: string
  baseUrl?: string
  createdAt: string
}

export interface GeneratedToolDto {
  id: string
  connectionId: string
  name: string
  description?: string
  enabled: boolean
  method?: string
  path?: string
}

// ── Connector services ────────────────────────────────────────────────────────
export type AuthScheme = 'OAUTH2' | 'API_KEY' | 'BASIC' | 'CUSTOM' | 'NO_AUTH'

export interface ServiceInfo {
  id: string
  name: string
  slug: string
  description?: string
  category?: string
  baseUrl?: string
  authScheme: AuthScheme
  connectionStatus: 'NEW' | 'CONNECTED' | 'NEEDS_REAUTH' | 'ERROR'
  credentialPresent: boolean
  versionStatus: 'draft' | 'live'
  liveVersion: number
  publishedAt?: string
  apiCount: number
  actionCount: number
  triggerCount: number
  createdAt: string
  updatedAt: string
}

export interface ServiceApi {
  id: string
  serviceId: string
  name: string
  label: string
  description?: string
  kind: 'request' | 'polling' | 'webhook'
  httpMethod: string
  pathTemplate: string
  inputSchema?: Record<string, unknown>
  paramMapping?: Record<string, unknown>
  sideEffecting: boolean
  enabled: boolean
}

export interface ResourceField { key: string; label?: string; type?: string; required?: boolean }

export interface ServiceResource {
  id: string
  serviceId: string
  name: string
  label: string
  description?: string
  fields: ResourceField[]
  idField?: string
}

export interface ServiceAction {
  id: string
  serviceId: string
  name: string
  label: string
  description?: string
  apiId: string
  resourceId?: string
  enabled: boolean
  sideEffecting: boolean
  toolName: string
  agentIds: string[]
}

export interface ServiceTrigger {
  id: string
  serviceId: string
  name: string
  label: string
  description?: string
  /** The list API a polling trigger calls; an instant trigger has none. */
  apiId?: string | null
  resourceId?: string
  /** polling: Jizza checks a list API; webhook: the service calls Jizza (instant). */
  kind: 'polling' | 'webhook'
  pollIntervalMinutes: number
  itemsPath?: string
  idField: string
  enabled: boolean
  lastPolledAt?: string
  /** The address the service calls, for an instant trigger. */
  webhookUrl?: string | null
  /** A signing secret is set, so unsigned calls are refused. */
  signed?: boolean
  signatureHeader?: string | null
  signaturePrefix?: string | null
  lastReceivedAt?: string | null
  /** The workflows this trigger starts. */
  workflowIds?: string[]
}

/** A service trigger a workflow can start from. */
export interface ServiceTriggerChoice {
  serviceId: string
  serviceName: string
  triggerId: string
  label: string
  kind: 'polling' | 'webhook'
  enabled: boolean
  live: boolean
  workflowIds: string[]
}

export interface ServiceVariable {
  id: string
  serviceId: string
  name: string
  description?: string
  value?: string
  secret: boolean
  valueSet: boolean
}

export interface ServiceRun {
  id: string
  kind: 'action' | 'trigger' | 'test'
  refName?: string
  source: string
  status: 'ok' | 'error'
  durationMs?: number
  input?: unknown
  output?: unknown
  error?: string
  createdAt: string
}

export interface ServiceDetail {
  service: ServiceInfo
  apis: ServiceApi[]
  resources: ServiceResource[]
  actions: ServiceAction[]
  triggers: ServiceTrigger[]
  variables: ServiceVariable[]
  /** Where the OAuth provider sends the user back; register it with the provider. */
  oauthRedirectUri: string
}

export interface TriggerSample { ok: boolean; error?: string; totalItems: number; newItems: number; items: unknown[] }

export interface ToolRunResult { ok: boolean; output?: unknown; error?: string }

export interface ConnectionDetail {
  id: string
  serviceName: string
  authScheme: AuthScheme
  clientId?: string
  clientSecretSet: boolean
  authorizationUrl?: string
  accessTokenUrl?: string
  refreshTokenUrl?: string
  scopes?: string
  scopeSeparator?: string
  pkce: boolean
  tokenPlacement?: 'HEADER' | 'QUERY' | 'BODY'
  grantType?: string
  tokenExpiresAt?: string
  tokenPresent: boolean
  extraFields?: { apiKey?: { name?: string; prefix?: string; in?: 'header' | 'query' } } | null
  status: 'NEW' | 'CONNECTED' | 'NEEDS_REAUTH' | 'ERROR'
}

// ── Workflows ─────────────────────────────────────────────────────────────────
export interface WorkflowDto {
  id: string
  name: string
  description?: string
  graph: unknown
  origin: string
  status: string
  version: number
  owningAgentId?: string
  /** The repeating task an agent learned it from. */
  sourceTaskId?: string
  createdAt: string
  /** Kept in the workflow library for Jizza to reuse; absent when it is not. */
  reuse?: ReuseProfile
  /** On: it starts from its triggers, such as a form submission. */
  enabled?: boolean
  /** The form whose submissions start it. */
  formId?: string | null
  /** Other starts, such as "a job reaches me" (kind org_job_reaches_me, with the organization it is for). */
  triggerConfig?: { kind?: string; organizationId?: string; blueprintId?: string; stage?: string } | null
}

export type RunStatus = 'RUNNING' | 'PAUSED_WAITING_INSTRUCTION' | 'WAITING' | 'DONE' | 'FAILED' | 'CANCELLED'

export interface RunStepDto {
  id: string
  nodeId: string
  status: 'DONE' | 'FAILED' | 'SKIPPED'
  output?: unknown
  attempts: number
  finishedAt?: string
}

export interface RunDto {
  id: string
  workflowId: string
  version: number
  status: RunStatus
  currentNode?: string
  createdAt: string
  updatedAt: string
  steps?: RunStepDto[]
}

export interface SkillDto {
  id: string
  workflowId: string
  name: string
  description?: string
}

// ── Procedures ────────────────────────────────────────────────────────────────
/** A workflow an agent wrote down from a repeating task, with what the review screen needs. */
export interface ProcedureSummary {
  workflow: WorkflowDto
  disabled: boolean
  reviewFeedback?: string | null
  /** The task it was learned from. */
  sourceTaskTitle?: string | null
  /** The version that task follows now; absent when the task follows none of it. */
  boundVersion?: number | null
  agentName?: string | null
}

// ── Guardrails ────────────────────────────────────────────────────────────────
/** Auto, Ask me, Let Jizza decide, Never. */
export type GuardrailMode = 'ALLOW' | 'ASK' | 'JIZZA' | 'DENY'

export type ActionType = 'READ' | 'DRAFT' | 'CREATE' | 'UPDATE' | 'DELETE' | 'SEND' | 'MONEY'

/** What a looser rule needs before it applies; anything unmet means the user is asked. */
export interface GuardrailLimits {
  maxValue?: number
  field?: string
  condition?: string
  conditionLabel?: string
  budget?: { max: number; per: string; field?: string }
  maxCalls?: { count: number; per: string }
  activeHours?: { days?: string[]; from: string; to: string; zone: string }
  [key: string]: unknown
}

export interface AutonomyRuleDto {
  id?: string
  agentId?: string | null
  toolRef?: string
  rule: GuardrailMode
  limits?: GuardrailLimits | null
  precedence: number
  workflowId?: string | null
  workflowVersion?: number | null
  nodeId?: string | null
  locked?: boolean
  workspaceId?: string | null
}

export interface GuardrailDecision {
  rule: GuardrailMode
  reason: string
  matchedPolicy?: string
  policyId?: string | null
  actionType?: ActionType | null
  budgeted?: boolean
  /** Let Jizza decide was chosen, but Jizza is the agent acting, so the step asks instead. */
  jizzaActs?: boolean
}

export interface GuardrailCell {
  rule: GuardrailMode
  policyId?: string | null
  matched?: string
  locked: boolean
}

export interface AgentGuardrails {
  id: string
  key: string
  name: string
  orchestrator: boolean
  enabled: boolean
  modes: Record<ActionType, GuardrailCell>
  custom?: boolean
  parentAgentId?: string | null
  status?: AgentStatus
}

export interface QuietHours {
  start?: string | null
  end?: string | null
  timeZone?: string | null
}

export interface GuardrailsOverview {
  rules: AutonomyRuleDto[]
  agents: AgentGuardrails[]
  defaultRule: string
  paused: boolean
  quietHours?: QuietHours | null
}

export interface GuardrailStep {
  nodeId: string
  label?: string
  type: string
  agentId?: string | null
  agentName?: string | null
  toolName?: string | null
  actionType?: ActionType | null
  decision?: GuardrailDecision | null
  /** The same step under each agent that maintains the workflow; the first one leads. */
  perAgent?: { agentId: string; agentName?: string | null; decision: GuardrailDecision; orchestrator?: boolean }[]
  /** The step picks an item from a list the page shows at run time (such as a movie or a date). */
  listChoice?: boolean
}

export interface WorkflowGuardrails {
  workflowId: string
  name: string
  version: number
  owningAgentId?: string | null
  steps: GuardrailStep[]
  rules: AutonomyRuleDto[]
  /** The agents chosen to maintain it, lead first; empty means its owner, else Jizza. */
  maintainers?: { id: string; name?: string | null }[]
}

// ── Activity / Audit ──────────────────────────────────────────────────────────
export interface AuditEntryDto {
  id: string
  actorType: string
  actorId?: string
  actorName?: string
  action: string
  target?: string
  detail?: unknown
  requestId?: string
  hash: string
  createdAt: string
}

export interface ChainVerification {
  intact: boolean
  firstBrokenEntryId?: string
  entries: number
}

export type ActivitySeverity = 'INFO' | 'NOTICE' | 'WARNING' | 'CRITICAL'
export type ActorType = 'USER' | 'AGENT' | 'SYSTEM'

/** One audit entry as the activity explorer files it. */
export interface ActivityItem {
  id: string
  createdAt: string
  action: string
  label: string
  category: string
  group: string
  severity: ActivitySeverity
  actorType: ActorType
  actorId?: string
  actorName?: string
  target?: string
  detail?: unknown
  requestId?: string
  hash: string
}

export interface ActivityGroupCount { key: string; label: string; count: number }

export interface ActivityCategoryCount {
  key: string
  label: string
  icon: string
  count: number
  groups: ActivityGroupCount[]
}

export interface ActivityBucket { start: string; total: number; byCategory: Record<string, number> }

export interface ActivityPage {
  items: ActivityItem[]
  total: number
  categories: ActivityCategoryCount[]
  severities: Partial<Record<ActivitySeverity, number>>
  actors: Partial<Record<ActorType, number>>
  bucketUnit: 'hour' | 'day'
  buckets: ActivityBucket[]
  truncated: boolean
  /** Calls per app the agents reached, under the other filters. */
  apps?: Record<string, number>
}

export interface ActivityCatalog {
  categories: ActivityCategoryCount[]
  severities: ActivitySeverity[]
  actors: ActorType[]
}

// ── Run history ───────────────────────────────────────────────────────────────
export type TriggerKind = 'manual' | 'webhook' | 'schedule' | 'agent' | 'event' | 'device' | 'form' | 'subworkflow' | 'other'

export interface RunSummary {
  id: string
  workflowId: string
  workflowName: string
  version: number
  triggerSource?: string
  triggerKind: TriggerKind
  status: RunStatus
  startedAt: string
  endedAt?: string
  durationMs: number
  stepCount: number
  failedSteps: number
  error?: string
  failedNode?: string
  parentRunId?: string
}

export interface RunHistoryPage {
  items: RunSummary[]
  total: number
  stats: {
    total: number
    byStatus: Partial<Record<RunStatus, number>>
    avgDurationMs: number
    p95DurationMs: number
    successRate: number
  }
  bucketUnit: 'hour' | 'day'
  buckets: { start: string; done: number; failed: number; other: number }[]
  workflows: { id: string; name: string; runs: number; failed: number }[]
  triggers: Partial<Record<TriggerKind, number>>
  truncated: boolean
}

export interface TraceStep {
  id: string
  nodeId: string
  label: string
  type?: string
  status: 'DONE' | 'FAILED' | 'SKIPPED'
  input?: unknown
  output?: unknown
  error?: string
  attempts: number
  startedAt?: string
  finishedAt?: string
  durationMs?: number
  /** For a failed device step: what the device said went wrong. */
  failure?: { kind: string; detail?: string; url?: string; files?: string[]; deviceId?: string; candidates: number } | null
}

export interface RunTrace {
  run: RunSummary
  input?: unknown
  result?: unknown
  nodes: { id: string; type: string; label: string }[]
  edges: { from: string; to: string; branch?: string }[]
  steps: TraceStep[]
  waitingOn?: string
  children: RunSummary[]
}

// ── Usage ─────────────────────────────────────────────────────────────────────
export interface UsageEntryDto {
  id: string
  model: string
  purpose?: string
  inputTokens: number
  outputTokens: number
  costUnits: number
  createdAt: string
}

export interface ModelBreakdown {
  model: string
  inputTokens: number
  outputTokens: number
  costUnits: number
}

export interface UsageSummary {
  windowStart: string
  windowEnd: string
  totalInputTokens: number
  totalOutputTokens: number
  totalCostUnits: number
  withinBudget: boolean
  budgetLimit?: number
  breakdown: ModelBreakdown[]
}

export type UsageDimension = 'MODEL' | 'AREA' | 'PURPOSE' | 'DAY'

export interface UsageTotals { calls: number; inputTokens: number; outputTokens: number; costUnits: number }

export interface UsageGroup { key: string; label: string; totals: UsageTotals; children: UsageGroup[] }

export interface UsageExplorePage {
  totals: UsageTotals
  groups: UsageGroup[]
  bucketUnit: 'hour' | 'day'
  buckets: { start: string; calls: number; tokens: number; costUnits: number }[]
  entries: UsageEntryDto[]
  models: string[]
  areas: string[]
  truncated: boolean
}

// ── Problem ───────────────────────────────────────────────────────────────────
export interface ProblemDetail {
  type: string
  title: string
  status: number
  detail?: string
  /** On `permission-denied`: the permission that was missing, and its area. */
  permission?: string
  module?: string
}

// ── Accounts, members and access ──────────────────────────────────────────────
export type WorkspaceType = 'PERSONAL' | 'ORGANIZATION' | 'FAMILY'
export type WorkspaceRole = 'OWNER' | 'ADMIN' | 'DEVELOPER' | 'USER'

export interface WorkspaceSummary {
  id: string
  type: WorkspaceType
  name: string
  role: WorkspaceRole
}

/** Who the signed-in person is in the active account, and what they may do there. */
export interface AuthorizationSnapshot {
  userId: string
  email: string
  platformRole: 'NONE' | 'SUPER_ADMIN'
  activeWorkspace: WorkspaceSummary
  /** The caller's role in the active account. */
  role: WorkspaceRole | null
  /** Granted permission names in the active account. */
  permissions: string[]
  /** Roles the caller may invite or assign in the active account. */
  assignableRoles: WorkspaceRole[]
  /** Personal first, then organizations by name. */
  workspaces: WorkspaceSummary[]
  pendingInvitationCount: number
  permissionsVersion: string
  /** Which of `workspaces` are listed publicly on Discover. */
  publicWorkspaceIds?: string[]
  /** False once the person owns an Organization: a person owns at most one. */
  canCreateOrganization?: boolean
  /** False once the person owns a Family: a person owns at most one. */
  canCreateFamily?: boolean
}

export interface PermissionDefinition {
  name: string
  label: string
  description: string
  category: 'read' | 'read_and_write'
  module: string
  dependencies: string[]
}

export interface Member {
  id: string
  userId: string
  email: string
  role: WorkspaceRole
  status: 'ACTIVE' | 'SUSPENDED'
  joinedAt: string
  you: boolean
}

export type AccountSource = 'INDIVIDUAL_SIGNUP' | 'ORGANIZATION_SIGNUP' | 'ORGANIZATION_CREATED' | 'FAMILY_CREATED' | 'EXISTING'

/** An Individual or Team account registered in Jizza Public. publicRole is its owner's role there. */
export interface RegisteredAccount {
  workspaceId: string
  name: string
  type: WorkspaceType
  ownerUserId: string
  ownerEmail: string
  source: AccountSource
  registeredAt: string
  publicRole: WorkspaceRole
}

/** Every account registered in the platform's Public organization, for the Super Admin. */
export interface AccountRegistry {
  workspaceId: string
  workspaceName: string
  accounts: RegisteredAccount[]
}

export type InvitationStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'REVOKED' | 'EXPIRED'

/** A membership request as the organization sees it. */
export interface Invitation {
  id: string
  email: string
  role: WorkspaceRole
  status: InvitationStatus
  invitedByEmail: string
  createdAt: string
  expiresAt: string
  respondedAt: string | null
}

/** A membership request as the invited person sees it. */
export interface ReceivedInvitation {
  id: string
  workspaceId: string
  workspaceName: string
  role: WorkspaceRole
  invitedByEmail: string
  createdAt: string
  expiresAt: string
}

// ── MCP servers (connectors that speak the Model Context Protocol) ─────────────

export type McpAuthType = 'NONE' | 'BEARER' | 'HEADER' | 'OAUTH'

export interface McpTool {
  /** The server's own name for the tool. */
  name: string
  /** What agents see: mcp_<server>__<tool>. */
  toolName: string
  title?: string | null
  description?: string | null
  inputSchema?: Record<string, unknown> | null
  enabled: boolean
  /** What it does: yours, or Jizza's suggestion from its name. Null is judged as moving money. */
  actionType?: ActionType | null
  /** True while actionType is Jizza's suggestion and you haven't changed it. */
  suggested?: boolean
  /** The shape of what it returns, as JSON Schema: the server's own, or learnt from a run. */
  outputSchema?: Record<string, unknown> | null
  /** Where outputSchema came from. */
  outputSource?: 'server' | 'learnt' | null
  /** What the server claims (read-only, destructive); a hint only. */
  serverHint?: string | null
}

export interface McpServer {
  id: string
  name: string
  slug: string
  url: string
  authType: McpAuthType
  headerName?: string | null
  secretPresent: boolean
  signedIn: boolean
  enabled: boolean
  agentKeys: string[]
  redactArguments: boolean
  status: 'new' | 'connected' | 'needs_auth' | 'error'
  lastError?: string | null
  serverName?: string | null
  serverVersion?: string | null
  tools: McpTool[]
  toolsRefreshedAt?: string | null
  createdAt?: string | null
  /** The tool it signs you in by, inside its own session (Zerodha Kite's login), if any. */
  signInTool?: string | null
  /** When that tool last answered since the session opened; null after every restart of Jizza. */
  sessionSignInAt?: string | null
  /** How Jizza reaches it: streamable HTTP, the older SSE, or through the desktop app on a computer. */
  transport?: McpTransport
  /** For a server on a computer: the paired app it runs on, and its name there. */
  deviceId?: string | null
  deviceServer?: string | null
}

export type McpTransport = 'streamable_http' | 'sse' | 'device'

/** ready, needs_sign_in, failing, not_set_up, off or offline. */
export type ConnectorHealth = 'ready' | 'needs_sign_in' | 'failing' | 'not_set_up' | 'off' | 'offline'

/** A service, MCP server or device, as the Connectors hub shows each. */
export interface ConnectorCard {
  kind: 'service' | 'mcp' | 'device'
  id: string
  name: string
  detail?: string | null
  status: ConnectorHealth
  problem?: string | null
  toolCount: number
  /** How many of its tools only read, change something, move money, or have no type yet. */
  types: { read: number; change: number; money: number; unset: number }
  /** Agent keys; '*' is every agent. */
  agentKeys: string[]
  /** A service where some of these agents have only some of its actions. */
  partial: boolean
  lastUsedAt?: string | null
  path: string
}

export interface McpServerInput {
  name?: string
  url?: string
  authType?: McpAuthType
  headerName?: string
  secret?: string
  enabled?: boolean
  agentKeys?: string[]
  redactArguments?: boolean
  oauthClientId?: string
  oauthClientSecret?: string
  oauthScopes?: string
  transport?: McpTransport
  deviceId?: string
  deviceServer?: string
}

export type McpCatalogCategory = 'personal' | 'professional' | 'finance' | 'health'

/** A ready-made MCP server from Jizza's catalog, installed with one click. */
export interface McpCatalogEntry {
  id: string
  name: string
  publisher: string
  category: McpCatalogCategory
  description: string
  url: string
  authType: McpAuthType
  headerName?: string | null
  /** What to call the token or key a BEARER or HEADER server asks for. */
  secretLabel?: string | null
  /** The service hands out no OAuth client, so you bring your own. */
  ownClient: boolean
  oauthScopes?: string | null
  /** The agents that get it by default; ones you don't have are skipped. */
  agentKeys: string[]
  note?: string | null
  docsUrl?: string | null
}

export interface McpCatalog {
  entries: McpCatalogEntry[]
  /** The redirect URI an OAuth client of your own must allow. */
  redirectUri?: string | null
}

// ── Public organizations ─────────────────────────────────────────────────────

/** Only APPROVED shows on Discover (and PENDING, while an edit to a listed profile is in review). */
export type ListingStatus = 'NONE' | 'PENDING' | 'APPROVED' | 'REJECTED' | 'SUSPENDED'
export type ListingAction = 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN' | 'UNLISTED' | 'SUSPENDED' | 'REINSTATED'
export type JoinRequestStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED' | 'CANCELLED'

export interface ListingProfile {
  displayName: string
  description: string
  category: string
  logoUrl: string | null
  website: string | null
}

export interface ListingReview {
  id: string
  action: ListingAction
  actorEmail: string | null
  note: string | null
  createdAt: string
}

/** An organization's listing, as its Owner, Admin or a Super Admin sees it. */
export interface Listing {
  workspaceId: string
  workspaceName: string
  status: ListingStatus
  /** The profile being edited. */
  draft: ListingProfile | null
  /** The version on Discover, or null when it has none. */
  approved: ListingProfile | null
  visible: boolean
  changesSinceApproval: boolean
  submittedAt: string | null
  listedAt: string | null
  history: ListingReview[]
  /** Owner's view only. */
  submissionsLeftToday: number | null
}

export interface DirectoryEntry {
  id: string
  profile: ListingProfile
  listedAt: string | null
}

export interface DirectoryPage {
  items: DirectoryEntry[]
  total: number
  page: number
  pageSize: number
}

export interface JoinRequest {
  id: string
  workspaceId: string
  workspaceName: string
  email: string
  message: string | null
  status: JoinRequestStatus
  createdAt: string
  decidedAt: string | null
}

export interface DirectoryProfile extends DirectoryEntry {
  member: boolean
  pendingRequest: JoinRequest | null
}

// ── Devices (the Jizza Agent app on computers and phones) ─────────────────────

export type DevicePlatform = 'WINDOWS' | 'MACOS' | 'LINUX' | 'ANDROID' | 'IOS' | 'BROWSER' | 'OTHER'
export type DeviceStatus = 'ACTIVE' | 'DISABLED' | 'REVOKED'
/** What the Jizza app on a person's own phone may do with their account; each includes the ones before. */
export type PhoneAccess = 'READ' | 'APPROVE' | 'FULL'
export type DeviceCommandStatus = 'QUEUED' | 'DISPATCHED' | 'ACCEPTED' | 'RUNNING' | 'SUCCEEDED'
  | 'FAILED' | 'REJECTED' | 'EXPIRED' | 'CANCELLED'

export interface Device {
  id: string
  workspaceId: string
  /** Null for a shared machine enrolled with a token. */
  ownerUserId: string | null
  name: string
  platform: DevicePlatform
  osVersion: string | null
  appVersion: string | null
  protocolVersion: number | null
  status: DeviceStatus
  tags: string[]
  /** Where the device keeps its key: tpm, secure_enclave, keystore, keychain, browser or file. */
  keyStorage: string
  online: boolean
  /** idle, busy or locked, while online. */
  state: string | null
  capabilities: Record<string, unknown> | null
  /** What its app offered, as action@version. */
  actions: string[]
  shellEnabled: boolean
  blockedActions: string[]
  lastSeenAt: string | null
  createdAt: string
  /** Tools its app added itself (x-…), with their own input and output schemas. */
  tools: DeviceActionSpec[]
  /** Its saved items by kind (recordings, shortcuts, apps), for inputs marked x-items. */
  items: Record<string, DeviceItem[]>
  /** The machine's own host name; null when its app is too old to send one. */
  hostname: string | null
  /** Whether the owner wants the agent app to update itself. */
  autoUpdate: boolean
  /** Who paired it, or made the enrollment token it joined with. */
  createdBy: string | null
  createdByEmail: string | null
  updatedAt: string
  /**
   * For a newly paired personal device: when it may start approving sign-ins (its probation ends).
   * Absent or null once it may, or for a shared machine.
   */
  signInApprovalFrom?: string | null
}

export interface DeviceItem { id: string; name: string; description?: string }

export interface DeviceActionSpec {
  action: string
  version: number
  capability: string
  actionType: ActionType
  title: string
  description: string
  input: Record<string, unknown> | null
  output: Record<string, unknown> | null
  conditions: string[]
  platforms: string[]
  defaultTimeoutSec: number
}

export interface DeviceCommand {
  id: string
  deviceId: string
  deviceName: string
  userId: string
  runId: string | null
  nodeId: string | null
  action: string
  actionVersion: number
  input: unknown
  status: DeviceCommandStatus
  output: unknown
  errorCode: string | null
  error: string | null
  progress: string | null
  files: string[]
  deadlineAt: string
  createdAt: string
  dispatchedAt: string | null
  acceptedAt: string | null
  finishedAt: string | null
}

/** qrPayload doubles as the installation key a person pastes into a desktop agent. */
export interface DevicePairingCode { id: string; code: string; expiresAt: string; qrPayload: string }

export interface DevicePairingStatus {
  id: string
  expiresAt: string
  used: boolean
  expired: boolean
  /** The agent that used the key, once one has. */
  device: Device | null
}

export interface DeviceEnrollmentToken {
  id: string
  name: string
  /** Only in the answer that created it. */
  token: string | null
  usesLeft: number
  expiresAt: string
  tags: string[]
  createdBy: string
  createdAt: string
  revoked: boolean
}

export interface DeviceLogLine { ts: string; level: string; message: string; commandId: string | null }
