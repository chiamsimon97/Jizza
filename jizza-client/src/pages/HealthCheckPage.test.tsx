import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { HealthCheckPage } from './HealthCheckPage'
import { healthApi, type HealthReport } from '@/api/activity'

const none = { total: 0, items: [] }

afterEach(() => vi.restoreAllMocks())

describe('Health check', () => {
  it('lists what went wrong with a link to each', async () => {
    const report: HealthReport = {
      since: new Date().toISOString(), total: 3, runs: none, waiting: none,
      tools: { total: 2, items: [{ title: 'mcp_jira__create_issue', detail: '401 Unauthorized', times: 2, lastAt: new Date().toISOString(), link: '/activity' }] },
      schedules: { total: 1, items: [{ title: 'Morning summary', detail: 'mail server down', times: 2, lastAt: new Date().toISOString(), link: '/tasks/agent?focus=t1' }] },
    }
    vi.spyOn(healthApi, 'report').mockResolvedValue(report)
    renderWithSnapshot(<HealthCheckPage />, makeSnapshot())

    expect(await screen.findByText('3 problems in this window.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Morning summary/ })).toHaveAttribute('href', '/tasks/agent?focus=t1')
    expect(screen.getByText('401 Unauthorized')).toBeInTheDocument()
    expect(screen.getByText('No routine run failed.')).toBeInTheDocument()
  })

  it('says all is well when nothing went wrong', async () => {
    vi.spyOn(healthApi, 'report').mockResolvedValue({ since: '', total: 0, runs: none, tools: none, schedules: none, waiting: none })
    renderWithSnapshot(<HealthCheckPage />, makeSnapshot())
    expect(await screen.findByText(/All good/)).toBeInTheDocument()
  })
})
