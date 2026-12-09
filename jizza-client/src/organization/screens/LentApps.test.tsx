import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { orgLendsApi, type LendOverview } from '@/api/orgLends'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { orgSnapshot } from '@/organization/model/fixtures'
import { LentApps } from './LentApps'

const overview = (canLend: boolean): LendOverview => ({
  canLend,
  lends: [{
    id: 'l1', kind: 'mcp', sourceId: 's1', sourceName: 'Acme Jira', positionId: 'p1', positionName: 'PM Head',
    tools: ['create_issue'], askFirst: true, lentByName: 'Anita Rao', createdAt: '2026-12-09T10:00:00Z', sourceMissing: false,
  }],
  sources: canLend ? [{
    kind: 'api', id: 's2', name: 'Acme Billing', address: 'https://billing.acme.test', ready: true,
    tools: [{ name: 'list_invoices', label: 'List invoices', sideEffecting: false }, { name: 'send_invoice', label: 'Send invoice', sideEffecting: true }],
  }] : [],
  positions: [{ id: 'p1', name: 'PM Head' }, { id: 'p2', name: 'Engineering Head' }],
})

afterEach(() => vi.restoreAllMocks())

describe('Apps for job titles', () => {
  it('shows what is lent, and a member cannot lend', async () => {
    vi.spyOn(orgLendsApi, 'overview').mockResolvedValue(overview(false))
    renderWithSnapshot(<LentApps />, orgSnapshot('USER'), '/people/apps')
    expect(await screen.findByText(/Acme Jira/)).toBeInTheDocument()
    expect(screen.getByText(/create_issue\. The person approves each change first\./)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Take back' })).not.toBeInTheDocument()
    expect(screen.getByText(/Only the Owner or an Admin/)).toBeInTheDocument()
  })

  it('lends a connection to a job title', async () => {
    vi.spyOn(orgLendsApi, 'overview').mockResolvedValue(overview(true))
    const lend = vi.spyOn(orgLendsApi, 'lend').mockResolvedValue(overview(true).lends[0])
    renderWithSnapshot(<LentApps />, orgSnapshot('OWNER'), '/people/apps')
    fireEvent.change(await screen.findByLabelText('App'), { target: { value: 'api:s2' } })
    fireEvent.change(screen.getByLabelText('To'), { target: { value: 'p2' } })
    fireEvent.click(screen.getByLabelText(/Send invoice/))
    fireEvent.click(screen.getByRole('button', { name: 'Lend' }))
    await waitFor(() => expect(lend).toHaveBeenCalledWith({ kind: 'api', sourceId: 's2', positionId: 'p2', tools: ['send_invoice'], askFirst: true }))
  })

  it('says so when Organization mode is off', async () => {
    vi.spyOn(orgLendsApi, 'overview').mockRejectedValue(new ApiError(404, { type: 'about:blank', title: 'Not found', status: 404 }))
    renderWithSnapshot(<LentApps />, orgSnapshot('OWNER'), '/people/apps')
    expect(await screen.findByText('Organization mode is off')).toBeInTheDocument()
  })
})
