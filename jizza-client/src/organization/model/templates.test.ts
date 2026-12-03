import { describe, expect, it } from 'vitest'
import { checklist, importSummary, installPreview, installProblem, progressPercent, progressText, reportLines } from './templates'
import type { InstallReport, TemplateListing, TemplatePack } from '@/organization/templateTypes'

const it_: TemplatePack = { key: 'it-firm', version: 1, plan: 'organization', name: 'IT firm', description: '', units: 15, levels: 6, positions: 12, seats: 20, blueprints: 9, fitsThisAccount: true, installedBefore: false }
const family: TemplatePack = { ...it_, key: 'family', plan: 'family', name: 'Family', fitsThisAccount: false }
const listing = (empty: boolean): TemplateListing => ({ packs: [it_, family], accountIsEmpty: empty, accountPlan: 'organization' })

describe('templates', () => {
  it('refuses a pack for the wrong plan, with the plans named', () => {
    expect(installProblem(listing(true), family, 'empty')).toBe('Family installs into a Family-plan account. This is an Organization-plan account.')
  })

  it('refuses empty mode on an account that has things, but allows merge', () => {
    expect(installProblem(listing(false), it_, 'empty')).toMatch(/choose merge/i)
    expect(installProblem(listing(false), it_, 'merge')).toBeNull()
    expect(installProblem(listing(true), it_, 'empty')).toBeNull()
  })

  it('previews each mode, and says merge changes nothing that exists', () => {
    expect(installPreview(it_, 'merge').join(' ')).toMatch(/drafts/)
    expect(installPreview(it_, 'merge').join(' ')).toMatch(/Changes no team/)
    expect(installPreview(it_, 'empty')[0]).toBe('Creates 15 teams, 6 levels, 12 job titles and 20 seats, all vacant.')
  })

  it('has the right checklist for each pack', () => {
    expect(checklist('it-firm')).toContain('Make your HR head an Admin')
    expect(checklist('family')).toContain('Run a dry run of Monthly bills')
    expect(checklist('family')).not.toContain('Make your HR head an Admin')
  })

  it('puts the install report in plain lines', () => {
    const r = { pack: 'it-firm', version: 1, mode: 'merge', at: '', created: { units: 0, levels: 0, positions: 3, seats: 0, blueprints: 2, companyBlueprints: 1, teamBlueprints: 1, published: 0, drafts: 2, repeats: 1 },
      skipped: [{ kind: 'position', name: 'CEO', reason: 'exists' }], chooseUnit: [], notPublished: [], invitationsSent: 0, holidaysAdded: 0 } as InstallReport
    const lines = reportLines(r)
    expect(lines[0]).toBe('3 job titles added, 2 draft blueprints added, 0 teams created.')
    expect(lines).toContain('1 repeating job added, switched off until you fill them in.')
    expect(lines).toContain('1 item already here and left alone.')
    expect(lines.at(-1)).toBe('Invitations sent: 0. Holidays added: 0.')
  })

  it('says how far the invitations have got', () => {
    expect(progressText({ state: 'running', total: 200, sent: 120, skipped: 0 })).toBe('120 of 200 sent')
    expect(progressText({ state: 'done', total: 10, sent: 8, skipped: 2 })).toBe('8 of 10 sent, 2 passed over')
    expect(progressPercent({ state: 'running', total: 200, sent: 120, skipped: 0 })).toBe(60)
    expect(progressPercent({ state: 'none', total: 0, sent: 0, skipped: 0 })).toBe(0)
  })

  it('summarises a preview and an applied import', () => {
    const base = { unitsToCreate: 2, seatsToCreate: 5, seatsToFill: 3, unchanged: 1, errors: [], notes: [] }
    expect(importSummary({ ...base, applied: false })).toBe('5 seats to add, 3 planned names to fill, 2 teams to create, 1 unchanged.')
    expect(importSummary({ ...base, applied: true })).toMatch(/^Done: 5 seats added, 3 planned names filled, 2 teams created, 1 unchanged\. Nobody was invited\.$/)
  })
})
