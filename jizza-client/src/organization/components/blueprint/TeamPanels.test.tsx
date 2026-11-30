import { describe, expect, it } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { decodeGraph } from '@/organization/model/blueprint'
import { field, featureGraph, version } from '@/organization/model/blueprintFixtures'
import { brokenLines, mustHandBack, stageReturns, type ParentUse } from '@/organization/model/contract'
import { MustHandBackCard, UsedByCard } from './TeamPanels'
import { RouteList } from './RouteList'
import { VersionsList } from './VersionsList'

const uses: ParentUse[] = [
  { blueprintId: 'bp-feature', blueprintName: 'Feature idea', version: 5, stage: 'Engineering', returns: [field('build_link', 'link'), field('release_version'), field('effort_days', 'number'), field('known_limits', 'long_text', false)] },
  { blueprintId: 'bp-feature', blueprintName: 'Feature idea', version: 4, stage: 'Engineering', returns: [field('build_link', 'link'), field('release_version')] },
]
const mine = [field('build_link', 'link'), field('release_version'), field('effort_days', 'number'), field('known_limits', 'long_text', false)]

describe('team contract', () => {
  it('joins what every stage that opens the blueprint relies on, naming who relies on each field', () => {
    const lines = mustHandBack(uses, mine)
    expect(lines.map(l => l.key)).toEqual(['build_link', 'release_version', 'effort_days', 'known_limits'])
    expect(lines.every(l => l.met)).toBe(true)
    expect(lines[1].by).toEqual(['Feature idea v5, Engineering', 'Feature idea v4, Engineering'])
    expect(lines[3].required).toBe(false)
  })

  it('draws a red line on any promised field the draft no longer returns, and flags one made optional', () => {
    const draft = mine.filter(f => f.key !== 'release_version').map(f => (f.key === 'build_link' ? { ...f, required: false } : f))
    const lines = mustHandBack(uses, draft)
    expect(brokenLines(lines).map(l => l.key)).toEqual(['release_version'])
    expect(lines.find(l => l.key === 'build_link')!.weaker).toBe(true)

    render(<MustHandBackCard lines={lines} hasUses />)
    expect(screen.getByRole('alert')).toHaveTextContent('This draft no longer hands back a promised field.')
    const broken = screen.getByText('release version').closest('li')!
    expect(broken).toHaveAttribute('data-state', 'broken')
    expect(broken).toHaveTextContent('Not returned by this draft. Feature idea v5, Engineering; Feature idea v4, Engineering needs it.')
    expect(screen.getByText('build link').closest('li')).toHaveAttribute('data-state', 'weaker')
    expect(screen.getByText('effort days').closest('li')).toHaveAttribute('data-state', 'met')
  })

  it('reads what a stage returns from its published route, by the name used in "used by"', () => {
    const g = decodeGraph(featureGraph())
    expect(stageReturns(g, 'Engineering')!.map(f => f.key)).toEqual(['build_link', 'release_version'])
    expect(stageReturns(g, 'No such stage')).toBeNull()
  })

  it('says nothing is promised while no stage opens it', () => {
    render(<MustHandBackCard lines={[]} hasUses={false} />)
    expect(screen.getByText(/no stage opens this blueprint/)).toBeInTheDocument()
  })
})

describe('Used by', () => {
  it('lists blueprint, stage and what the stage relies on, and handles loading, error and empty', () => {
    const { rerender } = render(<UsedByCard uses={uses} loading={false} error={false} onRetry={() => {}} />)
    const rows = within(screen.getByRole('table')).getAllByRole('row').slice(1)
    expect(rows[0]).toHaveTextContent('Feature idea v5Engineeringbuild_link, release_version, effort_days, known_limits')
    rerender(<UsedByCard uses={[]} loading={false} error={false} onRetry={() => {}} />)
    expect(screen.getByText('No stage opens this blueprint yet.')).toBeInTheDocument()
    rerender(<UsedByCard uses={[]} loading error={false} onRetry={() => {}} />)
    expect(screen.getByRole('status')).toHaveTextContent('Loading where this is used')
    rerender(<UsedByCard uses={[]} loading={false} error onRetry={() => {}} />)
    expect(screen.getByRole('alert')).toHaveTextContent('Couldn’t load where this is used')
  })
})

describe('Versions', () => {
  it('says draft, published and in use, or older, newest first; it has no running-jobs column because the server does not send one', () => {
    render(<VersionsList current={4} versions={[version(3), version(5, { publishedAt: null, publishedByName: null }), version(4, { checkReport: { problems: [{ severity: 'WARNING', code: 'x', node: null, field: null, path: null, message: 'm' }] } })]} />)
    const rows = within(screen.getByRole('table')).getAllByRole('row').slice(1)
    expect(rows.map(r => r.textContent)).toEqual([
      expect.stringMatching(/^v5Draft/),
      expect.stringMatching(/^v4Published, in use.*, by Asha Rao1$/),
      expect.stringMatching(/^v3Older/),
    ])
    expect(screen.queryByText(/running jobs/i)).toBeNull()
  })
})

describe('Route as a list', () => {
  it('lists the route in order for a narrow screen, read-only, with who, needs, returns and send-backs', () => {
    const names = { unit: (id: string) => ({ name: id === 'u-eng' ? 'Engineering' : 'Backend', active: true }), seat: () => undefined }
    render(<RouteList graph={decodeGraph(featureGraph())} names={names} />)
    expect(screen.getByRole('note')).toHaveTextContent('Editing is for a desktop')
    const items = within(screen.getByRole('list')).getAllByRole('listitem')
    expect(items).toHaveLength(8)
    expect(items[0]).toHaveTextContent('1. Start')
    expect(items[2]).toHaveTextContent('Side by side')
    expect(items[2]).toHaveTextContent('Thenpath 1: BA; path 2: UI')
    expect(items[6]).toHaveTextContent('Engineering')
    expect(items[6]).toHaveTextContent('Needsuser_stories, screens')
    expect(items[6]).toHaveTextContent('Can send back toBA, UI')
    expect(screen.queryByRole('button')).toBeNull()
  })
})
