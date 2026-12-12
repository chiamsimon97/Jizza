import {
  MessageSquare, Inbox, Bot, Brain, ListTodo, Plug, Workflow, Braces, GitBranch, Shield, Activity, BarChart2,
  History, ShieldCheck, Users, Globe, ClipboardCheck, ClipboardList, UserCog, MonitorSmartphone, Video,
  Cpu, Repeat, LayoutDashboard, Building2, Route, Crown, SlidersHorizontal, Pill, Network, HeartPulse, Wallet, Home, Briefcase, BriefcaseBusiness,
  MessageCircle, BookOpen, type LucideIcon,
} from 'lucide-react'
import { PERMISSIONS } from '@/lib/permissions'
import { MEMBERS_PATH, orgHubs, PEOPLE_HUB, WORK_HUB } from '@/organization/nav'
import type { AuthorizationSnapshot } from '@/types'

/** One page inside a menu entry, shown as a tab at the top of the page. */
export interface NavTab {
  to: string
  label: string
  icon: LucideIcon
  permission?: string
  /**
   * `permission` is an organization permission (Blueprints). It is checked against what the person is
   * given in the organization (`access/me`), never the session's list, which holds ceilings. With no
   * `permission` the tab shows once `access/me` has answered.
   */
  org?: boolean
  /** Shown only to the platform's Super Admin. */
  superAdmin?: boolean
  /** Other paths that belong to this tab, such as an item's own page. */
  also?: string[]
  /** The page spans the full width (like Memory), so its tabs do too. */
  wide?: boolean
  /** Shown only while this server switch is on. */
  feature?: 'modules'
}

/**
 * One entry in the left menu. An entry with more than one tab groups similar pages: the menu shows it
 * once, and the pages switch with tabs inside it. Each tab keeps its own address, so old links still work.
 */
export interface NavHub {
  id: string
  label: string
  icon: LucideIcon
  tabs: NavTab[]
}

const hub = (id: string, label: string, icon: LucideIcon, tabs: NavTab[]): NavHub => ({ id, label, icon, tabs })
const single = (to: string, label: string, icon: LucideIcon, extra: Partial<NavTab> = {}) =>
  hub(to.slice(1), label, icon, [{ to, label, icon, ...extra }])

export const HUBS = {
  agents: hub('agents', 'Agents', Bot, [
    { to: '/agents', label: 'Agents', icon: Bot },
    { to: '/memory', label: 'Memory', icon: Brain, wide: true },
    { to: '/pages', label: 'Pages', icon: LayoutDashboard, feature: 'modules' },
  ]),
  // Routines (was Tasks and Build): everything Jizza does again and again, in one entry. Each page keeps
  // its address; Functions, for people who write their own logic, comes last.
  build: hub('build', 'Routines', Repeat, [
    { to: '/tasks', label: 'Scheduled tasks', icon: ListTodo },
    { to: '/workflows', label: 'Workflows', icon: Workflow },
    { to: '/recordings', label: 'Recordings', icon: Video },
    { to: '/procedures', label: 'Procedures', icon: GitBranch },
    { to: '/forms', label: 'Forms', icon: ClipboardList },
    { to: '/functions', label: 'Functions', icon: Braces },
  ]),
  activity: hub('activity', 'Activity', Activity, [
    { to: '/activity', label: 'Activity', icon: Activity },
    { to: '/runs', label: 'Routine runs', icon: History },
    { to: '/usage', label: 'Spending', icon: BarChart2 },
  ]),
  organization: hub('organization', 'Organization', Building2, [
    { to: '/members', label: 'Members', icon: Users, permission: PERMISSIONS.MEMBERS_VIEW },
    { to: '/organization/listing', label: 'Public listing', icon: Globe, permission: PERMISSIONS.LISTING_MANAGE },
    { to: '/organization/agent-templates', label: 'Shared agents', icon: Bot, permission: PERMISSIONS.AGENT_TEMPLATE_MANAGE },
    { to: '/organization/recipe-templates', label: 'Shared recipes', icon: BookOpen, permission: PERMISSIONS.AGENT_TEMPLATE_MANAGE },
  ]),
  work: WORK_HUB,
  people: PEOPLE_HUB,
  platform: hub('platform', 'Platform', Crown, [
    { to: '/admin/listings', label: 'Listing reviews', icon: ClipboardCheck, superAdmin: true },
    { to: '/admin/accounts', label: 'Registered accounts', icon: UserCog, superAdmin: true },
  ]),
} satisfies Record<string, NavHub>

export type HubId = keyof typeof HUBS

/**
 * Everything waiting on the person: approvals, questions, reviews and updates. It keeps the
 * /notifications address (and /inbox redirects there). Discover is no longer a menu entry: it opens
 * from the account menu as "Find an organization to join".
 */
const INBOX: NavHub = hub('notifications', 'Inbox', Inbox, [{ to: '/notifications', label: 'Inbox', icon: Inbox }])

/** The Individual account's menu: everyday work only. Configuration lives in Settings. */
/** Home: what is happening and what is waiting on the person; the landing page. */
export const HOME_HUB: NavHub = single('/home', 'Home', Home)

const personalMenu: NavHub[] = [
  HOME_HUB,
  single('/chat', 'Chat', MessageSquare),
  INBOX,
  HUBS.build,
  HUBS.agents,
  HUBS.activity,
]

/** Vita's Health and Kai's Money, after the Inbox, each only while the server's switch for it is on. */
export const HEALTH_HUB: NavHub = single('/health', 'Health', HeartPulse)
export const MONEY_HUB: NavHub = single('/money', 'Money', Wallet)
/** Cato's Work record (the user's career), while the server's professional switch is on. */
export const CAREER_HUB: NavHub = single('/career', 'Work', BriefcaseBusiness)

/** "My medicines today" (Vita 7.20), first in the menu for a person linked to their own health record. */
export const MY_MEDICINES_HUB: NavHub = single('/my-medicines', 'My medicines', Pill)

/**
 * An Organization account's menu. The organization has no agents of its own (spec 2.12): its work is
 * done by each member's own agents, so Agents here opens the person's own agents, Memory and Pages
 * (with pages shared to this organization and, for Owners and Admins, pages waiting for approval).
 */
const organizationMenu: NavHub[] = [
  HOME_HUB,
  INBOX,
  HUBS.agents,
  HUBS.organization,
]

/**
 * A Family account's menu: Members and the Inbox. Nobody works inside a Family; each member keeps their
 * own Individual account, where Health sharing is done. The Inbox is here so a member who can't see
 * Members still has a page in the menu (their home is the Inbox).
 */
const familyMenu: NavHub[] = [
  single('/family', 'Family', Home),
  single('/members', 'Members', Users, { permission: PERMISSIONS.MEMBERS_VIEW }),
  INBOX,
]

/** A group of Settings pages, shown as a heading in the Settings page's own list. */
export interface SettingsGroup { title: string; items: NavTab[] }

const personalSettings: SettingsGroup[] = [
  {
    title: 'Account',
    items: [
      { to: '/settings/general', label: 'General', icon: SlidersHorizontal },
      { to: '/settings/security', label: 'Security', icon: ShieldCheck },
      { to: '/settings/ai-models', label: 'AI models', icon: Cpu },
      { to: '/settings/devices', label: 'Devices', icon: MonitorSmartphone, permission: PERMISSIONS.DEVICE_VIEW },
      { to: '/settings/channels', label: 'Channels', icon: MessageCircle },
    ],
  },
  {
    title: 'Automation',
    items: [
      { to: '/connectors', label: 'Apps', icon: Plug, permission: PERMISSIONS.CONNECTOR_VIEW },
      { to: '/settings/apps', label: 'Ways into apps', icon: Route },
      { to: '/guardrails', label: 'Permissions', icon: Shield },
    ],
  },
]

const organizationSettings: SettingsGroup[] = [
  {
    title: 'Account',
    items: [
      { to: '/settings/general', label: 'General', icon: SlidersHorizontal },
      { to: '/settings/security', label: 'Security', icon: ShieldCheck },
      { to: '/settings/ai-models', label: 'AI models', icon: Cpu },
      { to: '/settings/devices', label: 'Devices', icon: MonitorSmartphone, permission: PERMISSIONS.DEVICE_VIEW },
      { to: '/settings/channels', label: 'Channels', icon: MessageCircle },
    ],
  },
  {
    title: 'Organization',
    items: [
      { to: '/connectors', label: 'Apps', icon: Plug, permission: PERMISSIONS.CONNECTOR_VIEW },
      { to: '/organization/guardrails', label: 'Organization limits', icon: Shield, permission: PERMISSIONS.GUARDRAILS_VIEW },
    ],
  },
]

/**
 * Shown while the server has Blueprints, so an Owner or Admin can turn it on from here. Not an `org` tab:
 * before it is on there is no access/me to ask, and the account role's ceiling is the whole rule.
 */
const blueprintsSettings: NavTab = {
  to: '/settings/blueprints', label: 'Blueprints', icon: Network, permission: PERMISSIONS.ORG_SETTINGS_MANAGE,
}

const familySettings: SettingsGroup[] = [
  {
    title: 'Account',
    items: [
      { to: '/settings/general', label: 'General', icon: SlidersHorizontal },
      { to: '/settings/security', label: 'Security', icon: ShieldCheck },
    ],
  },
]

function forType<T>(snapshot: AuthorizationSnapshot | undefined, personal: T, organization: T, family: T): T {
  const type = snapshot?.activeWorkspace.type
  return type === 'ORGANIZATION' ? organization : type === 'FAMILY' ? family : personal
}

/**
 * Whether the snapshot lets the user open this tab. A tab with `org` set asks `orgPermissions` (from
 * `access/me`) instead, and stays hidden until those are known.
 */
export function canOpen(tab: NavTab, snapshot: AuthorizationSnapshot | undefined, orgPermissions?: readonly string[]): boolean {
  // An org tab with no permission is open to anyone `access/me` has answered for.
  if (tab.org) return tab.permission ? !!orgPermissions?.includes(tab.permission) : !!orgPermissions
  if (!snapshot) return !tab.permission && !tab.superAdmin
  if (tab.permission && !snapshot.permissions.includes(tab.permission)) return false
  if (tab.superAdmin && snapshot.platformRole !== 'SUPER_ADMIN') return false
  return true
}

/** The hub with only the tabs this user can open, or null when there are none. */
export function visibleHub(h: NavHub, snapshot: AuthorizationSnapshot | undefined, orgPermissions?: readonly string[]): NavHub | null {
  const tabs = h.tabs.filter(t => canOpen(t, snapshot, orgPermissions))
  return tabs.length ? { ...h, tabs } : null
}

/** Whether a path belongs to a tab: its own address, or a page below it. */
export function pathMatches(tab: NavTab, pathname: string): boolean {
  return [tab.to, ...(tab.also ?? [])].some(p => pathname === p || pathname.startsWith(`${p}/`))
}

/**
 * An Organization account's menu once Blueprints is on: Jobs, People and Blueprints join it after the Inbox, and
 * Members moves under People so the Organization entry keeps the public listing and agent templates.
 */
function withBlueprints(menu: NavHub[]): NavHub[] {
  const out: NavHub[] = []
  const org = menu.some(h => h.id === 'organization')
  for (const h of menu) {
    if (org && h.id === 'notifications') {
      // Jobs, People and Blueprints come straight after the Inbox, as they do before it is turned on.
      out.push(h, ...orgHubs())
    } else if (h.id === 'organization') {
      out.push({ ...h, tabs: h.tabs.filter(t => t.to !== MEMBERS_PATH) })
    } else if (h.tabs.length === 1 && h.tabs[0].to === MEMBERS_PATH) {
      // A Family account's lone Members entry: People holds Members once Blueprints is on.
      out.push(...orgHubs())
    } else out.push(h)
  }
  return out
}

/** Organization and Family accounts can have Blueprints (spec 2.12); an Individual account never does. */
const canHaveBlueprints = (snapshot: AuthorizationSnapshot | undefined) =>
  snapshot?.activeWorkspace.type === 'ORGANIZATION' || snapshot?.activeWorkspace.type === 'FAMILY'

/**
 * The left menu for the active account, with what the role can't open left out. `blueprints` is true
 * only while Blueprints is on for this Organization account; off, the menu is exactly what it was.
 * `orgPermissions` is what `access/me` lists; the Blueprints tabs follow it, not the snapshot.
 */
/**
 * While the server has Blueprints but the account hasn't turned it on, its entries still show, each
 * opening the "turn it on" page (BlueprintsGate), so people can see the feature exists. An
 * Organization gets Work, People and Blueprints after the Inbox; a Family gets Household jobs.
 */
function withBlueprintsSetup(menu: NavHub[], snapshot: AuthorizationSnapshot | undefined): NavHub[] {
  const family = snapshot?.activeWorkspace.type === 'FAMILY'
  const entries = family
    ? [single('/work/panel', 'Household jobs', Workflow)]
    : [single('/work/panel', 'Jobs', Briefcase), single('/people/chart', 'People', Network), single('/blueprints', 'Blueprints', Workflow)]
  const at = menu.findIndex(h => h.id === (family ? 'family' : 'notifications'))
  return [...menu.slice(0, at + 1), ...entries, ...menu.slice(at + 1)]
}

export function menuFor(
  snapshot: AuthorizationSnapshot | undefined,
  opts: { myMedicines?: boolean; blueprints?: boolean; blueprintsSetup?: boolean; orgPermissions?: readonly string[]; health?: boolean; money?: boolean; work?: boolean } = {},
): { main: NavHub[]; platform: NavHub | null } {
  const areas = [...(opts.health ? [HEALTH_HUB] : []), ...(opts.money ? [MONEY_HUB] : []), ...(opts.work ? [CAREER_HUB] : [])]
  const withAreas = [...personalMenu.slice(0, 3), ...areas, ...personalMenu.slice(3)]
  const personal = opts.myMedicines ? [MY_MEDICINES_HUB, ...withAreas] : withAreas
  const picked = forType(snapshot, personal, organizationMenu, familyMenu)
  const base = !canHaveBlueprints(snapshot) ? picked
    : opts.blueprints ? withBlueprints(picked)
    : opts.blueprintsSetup ? withBlueprintsSetup(picked, snapshot)
    : picked
  return {
    main: base.map(h => visibleHub(h, snapshot, opts.orgPermissions)).filter((h): h is NavHub => h !== null),
    platform: visibleHub(HUBS.platform, snapshot),
  }
}

/** The Settings page's list for the active account. `blueprints` adds the Blueprints page when the server has it. */
export function settingsFor(snapshot: AuthorizationSnapshot | undefined, opts: { blueprints?: boolean } = {}): SettingsGroup[] {
  const picked = forType(snapshot, personalSettings, organizationSettings, familySettings)
  // An Organization lists it under Organization; a Family, which has only Account, under Account.
  const home = picked.some(g => g.title === 'Organization') ? 'Organization' : 'Account'
  const base = opts.blueprints && canHaveBlueprints(snapshot)
    ? picked.map(g => g.title === home ? { ...g, items: [...g.items, blueprintsSettings] } : g)
    : picked
  return base
    .map(g => ({ ...g, items: g.items.filter(i => canOpen(i, snapshot)) }))
    .filter(g => g.items.length > 0)
}

/** Addresses Settings opens on besides /settings/*: they show as a section of the Settings dialog. */
const SETTINGS_SECTIONS_OUTSIDE = ['/connectors', '/guardrails', '/organization/guardrails']

/**
 * Whether an address is a Settings section. Settings opens as a dialog over the page the person was
 * on, so these addresses keep working as links to that dialog. Pages below one, such as a
 * connector's editor, are full pages of their own.
 */
export function isSettingsPath(pathname: string): boolean {
  const path = pathname.replace(/\/+$/, '') || '/'
  // An app's own editor (/connectors/<service> or /connectors/mcp/<server>) opens inside Settings too.
  return path === '/settings' || path.startsWith('/settings/') || path.startsWith('/connectors/') || SETTINGS_SECTIONS_OUTSIDE.includes(path)
}

export interface MenuSection { title: string | null; hubs: NavHub[] }

const ORG_SECTION = new Set(['work', 'people', 'blueprints', 'organization'])

/**
 * The menu in sections (redesign 2026-12). An Organization account reads as two places: the organization's
 * own work (Jobs, People, Blueprints, Organization) and the person's own (My agents). Home and the Inbox sit
 * above both. Other accounts keep one plain list.
 */
export function menuSections(main: NavHub[], snapshot: AuthorizationSnapshot | undefined): MenuSection[] {
  if (snapshot?.activeWorkspace.type !== 'ORGANIZATION') return [{ title: null, hubs: main }]
  const top = main.filter(h => !ORG_SECTION.has(h.id) && h.id !== 'agents')
  const org = main.filter(h => ORG_SECTION.has(h.id))
  const you = main.filter(h => h.id === 'agents').map(h => ({ ...h, label: 'My agents' }))
  return [
    { title: null, hubs: top },
    ...(org.length ? [{ title: 'Organization', hubs: org }] : []),
    ...(you.length ? [{ title: 'You', hubs: you }] : []),
  ]
}
