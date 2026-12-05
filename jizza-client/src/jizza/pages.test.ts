import { describe, expect, it } from 'vitest'
import { makeSnapshot } from '@/test/utils'
import { PAGES, canOpenPage } from './pages'

describe('Jizza opens the Blueprints pages by name', () => {
  it('sends "jobs" to the Jobs list in a shared account, never to Tasks', () => {
    expect(PAGES.jobs.path).toBe('/work/jobs')
    expect(PAGES.tasks.aliases).not.toContain('jobs')
    expect(canOpenPage('jobs', makeSnapshot('ORGANIZATION', 'USER'))).toBe(true)
    expect(canOpenPage('starter_packs', makeSnapshot('FAMILY', 'OWNER'))).toBe(true)
  })

  it('keeps them out of an Individual account, which has no Blueprints', () => {
    for (const key of ['jobs', 'work', 'org_chart', 'blueprints']) expect(canOpenPage(key, makeSnapshot('PERSONAL'))).toBe(false)
  })
})
