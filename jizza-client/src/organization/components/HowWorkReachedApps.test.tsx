import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { reachSummaryApi } from '@/api/orgLends'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, orgSnapshot } from '@/organization/model/fixtures'
import { HowWorkReachedApps } from './HowWorkReachedApps'

afterEach(() => vi.restoreAllMocks())

describe('How work reached apps', () => {
  it('counts calls by way in and lists the apps used most', async () => {
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ['org_insights_view', 'org_mode'] }))
    vi.spyOn(reachSummaryApi, 'get').mockResolvedValue({
      days: 7, jobs: 3, byMethod: { 'MCP connector': 5, 'RPA agent': 2 },
      apps: [{ app: 'Zoho CRM', method: 'MCP connector', calls: 5 }], lentUses: 2, lentFailures: 1,
    })
    renderWithSnapshot(<HowWorkReachedApps />, orgSnapshot('OWNER'))
    expect(await screen.findByRole('heading', { name: 'How work reached apps' })).toBeInTheDocument()
    expect(screen.getByText(/for 3 jobs/)).toBeInTheDocument()
    expect(screen.getByText('Zoho CRM (MCP connector): 5')).toBeInTheDocument()
    expect(screen.getByText(/2 uses, 1 failed/)).toBeInTheDocument()
  })

  it('stays hidden while Organization mode is off', async () => {
    vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions: ['org_insights_view'] }))
    const get = vi.spyOn(reachSummaryApi, 'get')
    renderWithSnapshot(<HowWorkReachedApps />, orgSnapshot('OWNER'))
    await new Promise(r => setTimeout(r, 50))
    expect(screen.queryByRole('heading', { name: 'How work reached apps' })).not.toBeInTheDocument()
    expect(get).not.toHaveBeenCalled()
  })
})
