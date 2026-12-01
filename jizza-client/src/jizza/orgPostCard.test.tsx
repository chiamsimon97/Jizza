import type { ReactNode } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { orgWorkApi } from '@/api/orgWork'
import type { OrgPostDraft } from '@/types'
import type { JobView } from '@/organization/jobTypes'
import { OrgPostCard } from './OrgPostCard'
import { execute } from './assistantStore'

const wrap = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return ({ children }: { children: ReactNode }) => <QueryClientProvider client={client}>{children}</QueryClientProvider>
}

const card: OrgPostDraft = {
  id: 'c1', organizationId: 'ws-acme', organization: 'Acme Soft', blueprintId: 'bp-feature', blueprint: 'Feature idea',
  title: 'UPI autopay', brief: '', priority: 'normal', wantedBy: null, allowConfidential: false,
  startForm: [
    { key: 'what', label: 'What', type: 'text', required: true },
    { key: 'why', label: 'Why', type: 'long_text', required: true },
  ],
  startValues: { what: 'UPI autopay' }, seats: [{ id: 's1', label: 'Delivery Manager · Delivery' }], units: [], leftOut: ['bogus: not on this form'],
}

afterEach(() => { vi.restoreAllMocks(); localStorage.clear() })

describe('OrgPostCard', () => {
  it('posts nothing until Post is pressed, and Post needs the required fields', async () => {
    const post = vi.spyOn(orgWorkApi, 'postJob').mockResolvedValue({ number: 'JOB-7' } as JobView)
    render(<OrgPostCard card={card} />, { wrapper: wrap() })
    expect(screen.getByText(/Nothing is posted until you press Post/)).toBeInTheDocument()
    expect(screen.getByText(/Left out: bogus/)).toBeInTheDocument()
    expect(post).not.toHaveBeenCalled()
    expect(screen.getByRole('button', { name: 'Post' })).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Why'), { target: { value: 'Customers ask' } })
    fireEvent.click(screen.getByRole('button', { name: 'Post' }))
    await waitFor(() => expect(post).toHaveBeenCalledTimes(1))
    const [ws, body] = post.mock.calls[0]
    expect(ws).toBe('ws-acme')
    expect(body).toMatchObject({ blueprintId: 'bp-feature', title: 'UPI autopay', fromSeatId: 's1', startValues: { what: 'UPI autopay', why: 'Customers ask' } })
    expect(await screen.findByRole('status')).toHaveTextContent('Posted as JOB-7')
  })

  it('Not now closes the card and posts nothing', () => {
    const post = vi.spyOn(orgWorkApi, 'postJob')
    render(<OrgPostCard card={card} />, { wrapper: wrap() })
    fireEvent.click(screen.getByRole('button', { name: 'Not now' }))
    expect(screen.queryByRole('region')).toBeNull()
    expect(post).not.toHaveBeenCalled()
  })

  it('makes the person choose a seat when they hold several', () => {
    render(<OrgPostCard card={{ ...card, startValues: { what: 'x', why: 'y' }, seats: [{ id: 'a', label: 'A' }, { id: 'b', label: 'B' }] }} />, { wrapper: wrap() })
    expect(screen.getByRole('button', { name: 'Post' })).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Post from'), { target: { value: 'b' } })
    expect(screen.getByRole('button', { name: 'Post' })).toBeEnabled()
  })

  it('shows the server’s refusal', async () => {
    vi.spyOn(orgWorkApi, 'postJob').mockRejectedValue(new Error('You may not start that blueprint.'))
    render(<OrgPostCard card={{ ...card, startValues: { what: 'x', why: 'y' } }} />, { wrapper: wrap() })
    fireEvent.click(screen.getByRole('button', { name: 'Post' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('You may not start that blueprint.')
  })

  it('an org_job_draft action becomes a card, and one without an organization is ignored', () => {
    expect(execute([{ type: 'org_job_draft', payload: card }], false).orgPosts).toEqual([card])
    expect(execute([{ type: 'org_job_draft', payload: { ...card, organizationId: '' } }], false).orgPosts).toBeUndefined()
  })
})
