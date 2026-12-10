import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { AppReachPage } from './AppReachPage'
import { appReachApi, type LentToMe, type ReachApp, type ReachInventory } from '@/api/appReach'
import { agentsApi } from '@/api/agents'
import type { AgentDto } from '@/types'

const zoho: ReachApp = {
  key: 'zoho.com', name: 'Zoho CRM', chosen: 'MCP', order: ['MCP', 'API'], pin: null,
  ways: [
    { method: 'MCP', kind: 'mcp', ref: 'm1', name: 'Zoho MCP', address: 'https://mcp.zoho.com', ready: true, count: 12, runRef: null },
    { method: 'API', kind: 'api', ref: 'c1', name: 'Zoho CRM', address: 'https://api.zoho.com', ready: true, count: 4, runRef: null },
  ],
}
const inventory: ReachInventory = {
  apps: [zoho],
  rpaAgents: [{ id: 'd1', name: 'Chromium browser', platform: 'browser', online: true }],
}

const jira: LentToMe = {
  orgId: 'o1', orgName: 'Acme Soft', kind: 'mcp', sourceId: 's1', sourceName: 'Acme Jira', method: 'MCP connector',
  tools: ['create_issue'], askFirst: true, lentBy: ['Anita Rao'], through: ['PM Head'], agentIds: ['j'], chosen: false,
  orgRules: [{ toolRef: '*:send', rule: 'deny' }],
}
const team = [
  { id: 'j', name: 'Jizza', orchestrator: true, status: 'active' },
  { id: 'k', name: 'Kai', orchestrator: false, status: 'active' },
] as unknown as AgentDto[]

afterEach(() => vi.restoreAllMocks())

describe('Ways into apps', () => {
  it('shows each app’s ladder and which way Jizza tries first', async () => {
    vi.spyOn(appReachApi, 'list').mockResolvedValue(inventory)
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    expect(await screen.findByRole('heading', { name: 'Zoho CRM' })).toBeInTheDocument()
    expect(screen.getByText('12 tools')).toBeInTheDocument()
    expect(screen.getByText('4 actions')).toBeInTheDocument()
    expect(screen.getByText('Tried first')).toBeInTheDocument()
    expect(screen.getByText(/Browser extension: Chromium browser/)).toBeInTheDocument()
    expect(screen.getByText(/pair the Mac agent/)).toBeInTheDocument()
  })

  it('pins a way as the only one', async () => {
    vi.spyOn(appReachApi, 'list').mockResolvedValue(inventory)
    const pin = vi.spyOn(appReachApi, 'pin').mockResolvedValue({ ...zoho, chosen: 'API', order: ['API'], pin: { method: 'API', only: true } })
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    fireEvent.change(await screen.findByLabelText('How Jizza reaches Zoho CRM'), { target: { value: 'API:only' } })
    await waitFor(() => expect(pin).toHaveBeenCalledWith('zoho.com', 'API', true))
  })

  it('goes back to the standard order', async () => {
    vi.spyOn(appReachApi, 'list').mockResolvedValue({ ...inventory, apps: [{ ...zoho, pin: { method: 'API', only: false } }] })
    const clear = vi.spyOn(appReachApi, 'clear').mockResolvedValue(inventory)
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    fireEvent.change(await screen.findByLabelText('How Jizza reaches Zoho CRM'), { target: { value: 'ladder' } })
    await waitFor(() => expect(clear).toHaveBeenCalledWith('zoho.com'))
  })

  it('says what to do when there are no apps', async () => {
    vi.spyOn(appReachApi, 'list').mockResolvedValue({ apps: [], rpaAgents: [] })
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    expect(await screen.findByText('No apps yet')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Add an app' })).toHaveAttribute('href', '/connectors')
  })
})

describe('Ways into apps: lent by an organization', () => {
  it('lists the apps an organization lends for its Jobs', async () => {
    const { lentApi } = await import('@/api/appReach')
    vi.spyOn(appReachApi, 'list').mockResolvedValue(inventory)
    vi.spyOn(lentApi, 'mine').mockResolvedValue([jira])
    vi.spyOn(agentsApi, 'list').mockResolvedValue(team)
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    expect(await screen.findByRole('heading', { name: 'Lent by your organization' })).toBeInTheDocument()
    expect(screen.getByText('Acme Jira')).toBeInTheDocument()
    expect(screen.getByText(/You approve each change first/)).toBeInTheDocument()
    expect(screen.getByText('Anita Rao, to PM Head')).toBeInTheDocument()
    expect(screen.getByText('Until you choose, only Jizza may use it.')).toBeInTheDocument()
    expect(screen.getByText("Acme Soft's rules come first")).toBeInTheDocument()
    expect(screen.getByText('Send messages: Never')).toBeInTheDocument()
    expect(screen.getByText('Connected')).toBeInTheDocument()
  })

  it('lets the person choose which of their agents may use it', async () => {
    const { lentApi } = await import('@/api/appReach')
    vi.spyOn(appReachApi, 'list').mockResolvedValue(inventory)
    vi.spyOn(lentApi, 'mine').mockResolvedValue([jira])
    vi.spyOn(agentsApi, 'list').mockResolvedValue(team)
    const choose = vi.spyOn(lentApi, 'chooseAgents').mockResolvedValue({ ...jira, agentIds: ['j', 'k'], chosen: true })
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    expect(await screen.findByLabelText('Jizza')).toBeChecked()
    fireEvent.click(await screen.findByLabelText('Kai'))
    await waitFor(() => expect(choose).toHaveBeenCalledWith(jira, ['j', 'k']))
  })

  it('says when no agent uses a lent app', async () => {
    const { lentApi } = await import('@/api/appReach')
    vi.spyOn(appReachApi, 'list').mockResolvedValue(inventory)
    vi.spyOn(lentApi, 'mine').mockResolvedValue([{ ...jira, agentIds: [], chosen: true }])
    vi.spyOn(agentsApi, 'list').mockResolvedValue(team)
    renderWithSnapshot(<AppReachPage />, makeSnapshot())
    expect(await screen.findByText('Connected, but no agent uses it')).toBeInTheDocument()
  })
})
