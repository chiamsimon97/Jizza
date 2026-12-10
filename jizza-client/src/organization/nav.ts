import { Briefcase, LayoutTemplate, KeyRound, LayoutDashboard, ListChecks, Network, Plug, Users, Workflow, type LucideIcon } from 'lucide-react'
import { PERMISSIONS } from '@/lib/permissions'
import { ORG_MODE_MARK } from '@/api/organization'
import type { NavHub, NavTab } from '@/components/layout/navigation'

/**
 * The menu entries Organization Blueprints adds to an Organization account (spec 7.1, review E-6):
 * Work, People and Blueprints. Their tabs carry `org`, so the menu follows `access/me`. `built` is false for a screen a later pull request brings; an entry
 * whose tabs are all unbuilt is left out, so the menu never has a dead link.
 */
interface OrgEntry { id: string; label: string; icon: LucideIcon; tabs: { built: boolean; tab: NavTab }[] }

const entry = (id: string, label: string, icon: LucideIcon, tabs: OrgEntry['tabs']): OrgEntry => ({ id, label, icon, tabs })

export const ORG_ENTRIES: Record<'work' | 'people' | 'blueprints', OrgEntry> = {
  work: entry('work', 'Jobs', Briefcase, [
    // Anyone with a place in the organization may open Work; what they see in it is decided by OrgAccess.
    { built: true, tab: { to: '/work/panel', label: 'Overview', icon: LayoutDashboard, org: true, also: ['/work/post'] } },
    { built: true, tab: { to: '/work/jobs', label: 'Jobs', icon: ListChecks, org: true } },
  ]),
  people: entry('people', 'People', Network, [
    { built: true, tab: { to: '/people/chart', label: 'Org chart', icon: Network, permission: PERMISSIONS.ORG_TREE_VIEW, org: true } },
    { built: true, tab: { to: '/people/access', label: 'Job titles and access', icon: KeyRound, permission: PERMISSIONS.ORG_TREE_VIEW, org: true } },
    // Organization mode: the organization's own connections lent to job titles, for members' agents.
    { built: true, tab: { to: '/people/apps', label: 'Apps for job titles', icon: Plug, permission: ORG_MODE_MARK, org: true } },
    // Members keeps its address and page; it moves under People while Blueprints is on.
    { built: true, tab: { to: '/members', label: 'Members', icon: Users, permission: PERMISSIONS.MEMBERS_VIEW } },
  ]),
  blueprints: entry('blueprints', 'Blueprints', Workflow, [
    { built: true, tab: { to: '/blueprints', label: 'Blueprints', icon: Workflow, permission: PERMISSIONS.BLUEPRINT_VIEW, org: true } },
    { built: true, tab: { to: '/blueprints/templates', label: 'Starter packs', icon: LayoutTemplate, permission: PERMISSIONS.ORG_TEMPLATES_INSTALL, org: true } },
  ]),
}

/** Members is shown under People, not under Organization, while Blueprints is on. */
export const MEMBERS_PATH = '/members'

function built(e: OrgEntry): NavHub {
  return { id: e.id, label: e.label, icon: e.icon, tabs: e.tabs.filter(t => t.built).map(t => t.tab) }
}

/** The Work entry, for the page tabs of the panel and the jobs. */
export const WORK_HUB: NavHub = built(ORG_ENTRIES.work)

/** The People entry, for the page tabs of the org chart and of Members. */
export const PEOPLE_HUB: NavHub = built(ORG_ENTRIES.people)

/** The entries to add, in menu order, with only the screens that exist. */
export function orgHubs(): NavHub[] {
  return [ORG_ENTRIES.work, ORG_ENTRIES.people, ORG_ENTRIES.blueprints].map(built).filter(h => h.tabs.length > 0)
}
