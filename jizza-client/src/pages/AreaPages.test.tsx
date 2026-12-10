import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { Route, Routes, useLocation } from 'react-router-dom'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { menuFor } from '@/components/layout/navigation'
import { agentsApi } from '@/api/agents'
import { vitaApi } from '@/api/vita'
import { AgentDetailPage } from './agents/AgentDetailPage'
import { HealthPage } from './AreaPages'

afterEach(() => vi.restoreAllMocks())

function Where() {
  const l = useLocation()
  return <p data-testid="where">{l.pathname}{l.search}</p>
}

describe('Health and Money in the menu', () => {
  it('adds Health and Money after the Inbox only while their switches are on', () => {
    const labels = (opts: { health?: boolean; money?: boolean }) => menuFor(makeSnapshot('PERSONAL'), opts).main.map(h => h.label)
    expect(labels({})).toEqual(['Home', 'Chat', 'Inbox', 'Routines', 'Agents', 'Activity'])
    expect(labels({ health: true, money: true })).toEqual(['Home', 'Chat', 'Inbox', 'Health', 'Money', 'Routines', 'Agents', 'Activity'])
    expect(labels({ money: true })).toEqual(['Home', 'Chat', 'Inbox', 'Money', 'Routines', 'Agents', 'Activity'])
  })

  it('never adds them to an Organization or Family menu', () => {
    expect(menuFor(makeSnapshot('ORGANIZATION', 'OWNER'), { health: true, money: true }).main.map(h => h.label)).not.toContain('Health')
    expect(menuFor(makeSnapshot('FAMILY'), { health: true, money: true }).main.map(h => h.label)).not.toContain('Money')
  })
})

describe('old agent-tab addresses', () => {
  it.each([
    ['/agents/a2?tab=health&person=p-amma&view=medicines', '/health?person=p-amma&view=medicines'],
    ['/agents/a1?tab=portfolio&view=goals', '/money?view=goals'],
  ])('%s opens %s', async (from, to) => {
    vi.spyOn(agentsApi, 'get').mockResolvedValue({ id: 'a2', key: 'health', name: 'Vita' } as never)
    vi.spyOn(agentsApi, 'list').mockResolvedValue([] as never)
    renderWithSnapshot(
      <Routes>
        <Route path="/agents/:agentId" element={<AgentDetailPage />} />
        <Route path="*" element={<Where />} />
      </Routes>, makeSnapshot('PERSONAL'), from)
    expect(await screen.findByTestId('where')).toHaveTextContent(to)
  })
})

describe('HealthPage', () => {
  it('says plainly when the server has health switched off', async () => {
    vi.spyOn(agentsApi, 'list').mockResolvedValue([{ id: 'a2', key: 'health', name: 'Vita' }] as never)
    vi.spyOn(vitaApi, 'status').mockResolvedValue({ enabled: false } as never)
    renderWithSnapshot(<HealthPage />, makeSnapshot('PERSONAL'))
    expect(await screen.findByText("Health isn't turned on here")).toBeInTheDocument()
  })
})
