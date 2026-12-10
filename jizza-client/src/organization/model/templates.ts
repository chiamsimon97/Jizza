import type { ImportResult, InstallMode, InstallReport, InviteProgress, TemplateListing, TemplatePack } from '@/organization/templateTypes'

export const planName = (plan: 'organization' | 'family') => (plan === 'family' ? 'Family' : 'Organization')

/** "a Family" or "an Organization", for a sentence. */
const withArticle = (plan: 'organization' | 'family') => (plan === 'family' ? 'a Family' : 'an Organization')

/** What a pack contains, in the order the card lists it. */
export function packFacts(p: TemplatePack): [string, number][] {
  return [['Teams', p.units], ['Levels', p.levels], ['Job titles', p.positions], ['Roles, all open', p.seats], ['Blueprints', p.blueprints]]
}

/** The steps after an install (spec 7.10): the pack's own, so a family is not told to seat its HR head. */
export function checklist(pack: string): string[] {
  return pack === 'family'
    ? ['Assign the Parents', 'Make the other Parent an Admin', 'Check the seven-day calendar', 'Run a dry run of Monthly bills']
    : ['Assign your leads', 'Make your HR head an Admin', 'Set working hours and holidays', 'Run a dry run of Feature idea']
}

/** Why this pack cannot be installed in this mode here, or null. */
export function installProblem(listing: TemplateListing, pack: TemplatePack, mode: InstallMode): string | null {
  if (!pack.fitsThisAccount) {
    return `${pack.name} installs into ${withArticle(pack.plan)}-plan account. This is ${withArticle(listing.accountPlan)}-plan account.`
  }
  if (mode === 'empty' && !listing.accountIsEmpty) {
    return 'This account already has people, job titles or blueprints. Choose merge to add the pack’s job titles and blueprints as drafts.'
  }
  return null
}

/** What choosing this mode would do, before anything is written. */
export function installPreview(pack: TemplatePack, mode: InstallMode): string[] {
  if (mode === 'merge') {
    return [
      `Adds the job titles of ${pack.name} that you do not have, up to ${pack.positions}.`,
      `Adds its blueprints as drafts, up to ${pack.blueprints}, for you to check and publish.`,
      'Changes no team, role, level, setting or blueprint you already have.',
      'Sends no invitation and adds no holiday.',
    ]
  }
  return [
    `Creates ${pack.units} teams, ${pack.levels} levels, ${pack.positions} job titles and ${pack.seats} roles, all open.`,
    `Creates and publishes ${pack.blueprints} blueprints.`,
    'Sets the working calendar, with no holidays.',
    'Sends no invitation.',
  ]
}

export const plural = (n: number, one: string, many = `${one}s`) => `${n} ${n === 1 ? one : many}`

/** The install report in plain lines. */
export function reportLines(r: InstallReport): string[] {
  const c = r.created
  const lines = r.mode === 'merge'
    ? [`${plural(c.positions, 'job title')} added, ${plural(c.drafts, 'draft blueprint')} added, ${plural(c.units, 'team')} created.`]
    : [`${plural(c.units, 'team')}, ${plural(c.levels, 'level')}, ${plural(c.positions, 'job title')} and ${plural(c.seats, 'role')} created; ${plural(c.published, 'blueprint')} published.`]
  if (c.repeats > 0) lines.push(`${plural(c.repeats, 'repeating job')} added, switched off until you fill them in.`)
  if (r.skipped.length > 0) lines.push(`${plural(r.skipped.length, 'item')} already here and left alone.`)
  if (r.notPublished.length > 0) lines.push(`Kept as drafts because the publish check found a problem: ${r.notPublished.map(n => n.blueprint).join(', ')}.`)
  lines.push(`Invitations sent: ${r.invitationsSent}. Holidays added: ${r.holidaysAdded}.`)
  return lines
}

// ── Import people ───────────────────────────────────────────────────────────

export function importSummary(r: ImportResult): string {
  const parts = [`${plural(r.seatsToCreate, 'role')} to add`, `${plural(r.seatsToFill, 'planned name')} to fill`, `${plural(r.unitsToCreate, 'team')} to create`, `${r.unchanged} unchanged`]
  return r.applied
    ? `Done: ${parts.join(', ').replace(/ to add/, ' added').replace(/ to fill/, ' filled').replace(/ to create/, ' created')}. Nobody was invited.`
    : `${parts.join(', ')}.`
}

/** "120 of 200 sent", with what was passed over, if any. */
export function progressText(p: InviteProgress): string {
  const base = `${p.sent} of ${p.total} sent`
  return p.skipped > 0 ? `${base}, ${p.skipped} passed over` : base
}

export const progressPercent = (p: InviteProgress) => (p.total === 0 ? 0 : Math.min(100, Math.round(((p.sent + p.skipped) / p.total) * 100)))

export const MAX_IMPORT_BYTES = 2_000_000
