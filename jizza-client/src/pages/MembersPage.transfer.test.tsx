import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { workspacesApi } from '@/api/workspaces'
import { CONTEXT_KEY } from '@/auth/useAuthorization'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import type { Member } from '@/types'
import { MembersPage } from './MembersPage'

const member = (id: string, email: string, role: Member['role'], you = false): Member =>
  ({ id, userId: `u-${id}`, email, role, status: 'ACTIVE', joinedAt: '2026-11-28T08:00:00Z', you })

const ME = member('m1', 'me@example.com', 'OWNER', true)
const ADMIN = member('m2', 'asha@acme.test', 'ADMIN')
const DEV = member('m3', 'dev@acme.test', 'DEVELOPER')

function renderMembers(members: Member[], role: Member['role'] = 'OWNER') {
  vi.spyOn(workspacesApi, 'members').mockResolvedValue(members)
  vi.spyOn(workspacesApi, 'invitations').mockResolvedValue([])
  return renderWithSnapshot(<MembersPage />, makeSnapshot('ORGANIZATION', role))
}

afterEach(() => vi.restoreAllMocks())

describe('Transfer ownership', () => {
  it('explains why the Owner can\'t leave and offers the transfer instead', () => {
    renderMembers([ME, ADMIN])
    expect(screen.getByText(/You're the Owner of Acme, so you can't leave yet/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Leave organization/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /Transfer ownership/ })).toBeEnabled()
  })

  it('lists only the Admins', async () => {
    renderMembers([ME, ADMIN, DEV])
    fireEvent.click(screen.getByRole('button', { name: /Transfer ownership/ }))
    const dialog = within(await screen.findByRole('dialog', { name: 'Transfer ownership' }))
    expect(await dialog.findByRole('radio', { name: 'asha@acme.test' })).toBeInTheDocument()
    expect(dialog.getAllByRole('radio')).toHaveLength(1)
    expect(dialog.queryByText('dev@acme.test')).not.toBeInTheDocument()
    expect(dialog.getByRole('button', { name: 'Make Owner' })).toBeDisabled()
  })

  it('says to make someone an Admin first when there is none', async () => {
    renderMembers([ME, DEV])
    fireEvent.click(screen.getByRole('button', { name: /Transfer ownership/ }))
    const dialog = within(await screen.findByRole('dialog', { name: 'Transfer ownership' }))
    expect(await dialog.findByText(/There's no Admin in Acme yet/)).toBeInTheDocument()
    expect(dialog.getByText(/first make someone an Admin/)).toBeInTheDocument()
    expect(dialog.queryByRole('button', { name: 'Make Owner' })).not.toBeInTheDocument()
  })

  it('hands ownership over, after which the old Owner is an Admin who can leave', async () => {
    const asAdmin = makeSnapshot('ORGANIZATION', 'ADMIN')
    const transfer = vi.spyOn(workspacesApi, 'transferOwnership').mockResolvedValue(asAdmin)
    const { client } = renderMembers([ME, ADMIN])
    fireEvent.click(screen.getByRole('button', { name: /Transfer ownership/ }))
    const dialog = within(await screen.findByRole('dialog', { name: 'Transfer ownership' }))
    fireEvent.click(await dialog.findByRole('radio', { name: 'asha@acme.test' }))
    fireEvent.click(dialog.getByRole('button', { name: 'Make Owner' }))
    await waitFor(() => expect(transfer).toHaveBeenCalledWith('m2'))
    expect(await screen.findByText(/asha@acme.test is now the Owner of Acme/)).toBeInTheDocument()
    expect(client.getQueryData(CONTEXT_KEY)).toEqual(asAdmin)
    expect(screen.getByRole('button', { name: /Leave organization/ })).toBeEnabled()
    expect(screen.queryByRole('button', { name: /Transfer ownership/ })).not.toBeInTheDocument()
  })

  it('shows the server\'s reason when the Admin already owns an organization', async () => {
    vi.spyOn(workspacesApi, 'transferOwnership')
      .mockRejectedValue(new Error('That person already owns an organization, so they can\'t take this one over.'))
    renderMembers([ME, ADMIN])
    fireEvent.click(screen.getByRole('button', { name: /Transfer ownership/ }))
    const dialog = within(await screen.findByRole('dialog', { name: 'Transfer ownership' }))
    fireEvent.click(await dialog.findByRole('radio', { name: 'asha@acme.test' }))
    fireEvent.click(dialog.getByRole('button', { name: 'Make Owner' }))
    expect(await dialog.findByText(/already owns an organization/)).toBeInTheDocument()
  })

  it('is not offered to an Admin, who can simply leave', () => {
    renderMembers([member('m1', 'owner@acme.test', 'OWNER'), member('m2', 'me@example.com', 'ADMIN', true)], 'ADMIN')
    expect(screen.queryByRole('button', { name: /Transfer ownership/ })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Leave organization/ })).toBeEnabled()
  })
})
