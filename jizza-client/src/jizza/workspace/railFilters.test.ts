import { describe, expect, it } from 'vitest'
import type { ConversationSummary } from '@/types'
import { DEFAULT_FILTERS, applyFilters, changedCount, groupRows, loadSections, saveSections } from './railFilters'

const now = new Date('2026-12-02T12:00:00')
const daysAgo = (n: number) => new Date(now.getTime() - n * 86_400_000).toISOString()
const row = (id: string, over: Partial<ConversationSummary> = {}): ConversationSummary => ({
  id, title: id, createdAt: daysAgo(1), lastMessageAt: daysAgo(0), pinned: false, archived: false,
  messageCount: 2, kind: 'main', stage: 'idle', ...over,
})

const rows = [
  row('plans'),
  row('budget', { stage: 'waiting', lastMessageAt: daysAgo(3) }),
  row('report', { stage: 'working', scheduled: true }),
  row('old', { lastMessageAt: daysAgo(40), createdAt: daysAgo(60) }),
  row('kai-thread', { kind: 'thread', lead: { id: 'k', key: 'finance', name: 'Kai' }, stage: 'waiting' }),
  row('vita-thread', { kind: 'thread', lead: { id: 'v', key: 'health', name: 'Vita' } }),
]
const ids = (r: ConversationSummary[]) => r.map(c => c.id)

describe('conversation list filters', () => {
  it('shows main chats by default, newest first', () => {
    expect(ids(applyFilters(rows, DEFAULT_FILTERS, false, now))).toEqual(['plans', 'report', 'budget', 'old'])
  })

  it('keeps threads a search found', () => {
    expect(ids(applyFilters(rows, DEFAULT_FILTERS, true, now))).toContain('kai-thread')
  })

  it('filters by state', () => {
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, state: 'working' }, false, now))).toEqual(['report'])
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, state: 'waiting', ledBy: 'anyone' }, false, now))).toEqual(['kai-thread', 'budget'])
  })

  it('treats an archived row with no stage as resolved', () => {
    const archived = [row('done', { stage: undefined, archived: true })]
    expect(ids(applyFilters(archived, { ...DEFAULT_FILTERS, state: 'resolved' }, false, now))).toEqual(['done'])
  })

  it('filters by last activity', () => {
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, activity: 'today' }, false, now))).toEqual(['plans', 'report'])
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, activity: '7d' }, false, now))).not.toContain('old')
  })

  it('filters by lead', () => {
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, ledBy: 'finance' }, false, now))).toEqual(['kai-thread'])
  })

  it('hides or groups scheduled conversations', () => {
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, scheduled: 'hidden' }, false, now))).not.toContain('report')
    const f = { ...DEFAULT_FILTERS, scheduled: 'grouped' as const }
    const groups = groupRows(applyFilters(rows, f, false, now), f, now)
    expect(groups[0]).toMatchObject({ label: 'Scheduled' })
    expect(ids(groups[0].rows)).toEqual(['report'])
  })

  it('sorts by title and by creation', () => {
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, sortBy: 'title' }, false, now))).toEqual(['budget', 'old', 'plans', 'report'])
    expect(ids(applyFilters(rows, { ...DEFAULT_FILTERS, sortBy: 'created' }, false, now)).at(-1)).toBe('old')
  })

  it('groups by date, state, lead or not at all, pinned always first', () => {
    const pinnedRows = [...rows, row('pinned', { pinned: true, lastMessageAt: daysAgo(10) })]
    const by = (groupBy: typeof DEFAULT_FILTERS.groupBy) => {
      const f = { ...DEFAULT_FILTERS, groupBy, ledBy: 'anyone' }
      return groupRows(applyFilters(pinnedRows, f, false, now), f, now).map(g => g.label)
    }
    expect(by('date')).toEqual(['Pinned', 'Today', 'Previous 7 days', 'Older'])
    expect(by('state')).toEqual(['Pinned', 'Waiting on you', 'In process', 'Idle'])
    expect(by('lead')).toEqual(['Pinned', 'Jizza', 'Kai', 'Vita'])
    expect(by('none')).toEqual(['Pinned', ''])
  })

  it('counts changed choices', () => {
    expect(changedCount(DEFAULT_FILTERS)).toBe(0)
    expect(changedCount({ ...DEFAULT_FILTERS, state: 'idle', sortBy: 'title' })).toBe(2)
  })

  it('keeps sections between visits and always has Recents', () => {
    localStorage.clear()
    expect(loadSections().sections.map(s => s.name)).toEqual(['Recents'])
    saveSections({ activeId: 'x', sections: [{ id: 'x', name: 'Waiting', filters: { ...DEFAULT_FILTERS, state: 'waiting' } }] })
    const loaded = loadSections()
    expect(loaded.sections.map(s => s.name)).toEqual(['Recents', 'Waiting'])
    expect(loaded.activeId).toBe('x')
    expect(loaded.sections[1].filters.state).toBe('waiting')
    localStorage.setItem('jizza.conversationRail.v1', '{not json')
    expect(loadSections().activeId).toBe('recents')
  })
})
