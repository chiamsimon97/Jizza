import { readFileSync } from 'fs'
import { resolve } from 'path'
import { describe, expect, it } from 'vitest'
import { PERMISSIONS } from '@/lib/permissions'
import { makeSnapshot } from '@/test/utils'
import { menuFor, settingsFor } from './navigation'
import before from '@/test/menuBeforeRedesign.json'

/**
 * Every place the left menu and Settings could take someone before the web redesign (release/M3_0_0 at
 * 762fc9d5, just before PR #217), per account type, role and switch state. The redesign may rename or
 * regroup entries, but a destination may not disappear: it must still be in the menu or Settings for
 * the same person, or be one of the moves below, and its address must still have a route.
 * The fixture was recorded from the old navigation.ts with the same snapshots (test/utils makeSnapshot).
 */
const MOVED: Record<string, { now: string; file: string; marker: string }> = {
  // Discover is the account menu's "Find an organization to join" now.
  '/discover': { now: 'Account menu › Find an organization to join', file: 'components/layout/AccountMenu.tsx', marker: 'to="/discover"' },
}

const ALL_PERMISSIONS = Object.values(PERMISSIONS as Record<string, string>)
const OPTIONS: Record<string, Parameters<typeof menuFor>[1]> = {
  'switches-off': {},
  'blueprints-not-on': { blueprintsSetup: true },
  'blueprints-on': { blueprints: true, orgPermissions: ALL_PERMISSIONS },
  'health+money+medicines': { health: true, money: true, myMedicines: true },
}

const src = (p: string) => readFileSync(resolve(__dirname, '../..', p), 'utf8')
const app = src('App.tsx')
const scenarios = (before as { scenarios: Record<string, string[]>; labels: Record<string, string> }).scenarios
const labels = (before as { labels: Record<string, string> }).labels

function hasRoute(path: string): boolean {
  if (app.includes(`path="${path}"`)) return true
  // A pattern route such as /tasks/:tab? or /functions/:functionId? also serves its base address.
  return [...app.matchAll(/path="([^"]+)"/g)].some(([, p]) => p.replace(/\/:[^/]+\?$/, '') === path)
}

describe('nothing in the menu was lost in the redesign', () => {
  for (const [key, paths] of Object.entries(scenarios)) {
    const [type, role, state] = key.split('/')
    it(`${type} ${role} (${state})`, () => {
      const snapshot = makeSnapshot(type as 'PERSONAL', role as 'OWNER')
      const now = new Set<string>()
      if (state === 'settings') {
        for (const g of settingsFor(snapshot, { blueprints: true })) for (const i of g.items) now.add(i.to)
      } else {
        for (const h of menuFor(snapshot, OPTIONS[state]).main) for (const t of h.tabs) now.add(t.to)
      }
      for (const path of paths) {
        expect(hasRoute(path), `${path} (${labels[path]}) has no route in App.tsx`).toBe(true)
        if (now.has(path)) continue
        const move = MOVED[path]
        expect(move, `${path} (was ${labels[path]}) is no longer reachable from the menu for ${key}`).toBeDefined()
        expect(src(move!.file), `${path} should now be at ${move!.now}`).toContain(move!.marker)
      }
    })
  }
})
