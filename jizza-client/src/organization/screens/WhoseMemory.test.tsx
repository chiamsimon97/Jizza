import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { orgMemoryApi, type AccountMemory } from '@/api/orgMemory'
import { orgSnapshot } from '@/organization/model/fixtures'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { WhoseMemory } from './WhoseMemory'

const acme: AccountMemory = {
  workspaceId: 'ws-acme', account: 'Acme Soft', initial: 'A', plan: 'Organization plan', blueprintsOn: true,
  agentsMayRead: true, agentsMayRemember: false, memories: 2,
}
const family: AccountMemory = {
  workspaceId: 'ws-fam', account: 'Joshi family', initial: 'J', plan: 'Family plan', blueprintsOn: true,
  agentsMayRead: false, agentsMayRemember: true, memories: 0,
}

function renderView(snapshot = makeSnapshot('PERSONAL')) {
  return renderWithSnapshot(
    <Routes><Route path="/memory/accounts" element={<WhoseMemory />} /></Routes>, snapshot, '/memory/accounts')
}

afterEach(() => vi.restoreAllMocks())

describe('WhoseMemory', () => {
  it('shows what is yours and a card for each shared account, with the switches and the count', async () => {
    vi.spyOn(orgMemoryApi, 'mine').mockResolvedValue({ accounts: [acme, family] })
    renderView()
    expect(await screen.findByText('Only you can read these. No account you belong to can.')).toBeInTheDocument()
    const card = screen.getByLabelText('Acme Soft')
    expect(within(card).getByText('Your agents may read its jobs: on')).toBeInTheDocument()
    expect(within(card).getByText('May remember job details: off')).toBeInTheDocument()
    expect(within(card).getByText('2')).toBeInTheDocument()
    const fam = screen.getByLabelText('Joshi family')
    expect(within(fam).getByRole('button', { name: 'Forget these' })).toBeDisabled()
    expect(screen.getByLabelText('What lives where')).toBeInTheDocument()
    expect(screen.queryByText(/For Admins of/)).not.toBeInTheDocument()
  })

  it('forgets after a confirmation, then reloads the counts', async () => {
    const mine = vi.spyOn(orgMemoryApi, 'mine').mockResolvedValue({ accounts: [acme] })
    const forget = vi.spyOn(orgMemoryApi, 'forget').mockResolvedValue({ workspaceId: 'ws-acme', forgotten: 2 })
    renderView()
    fireEvent.click(await within(await screen.findByLabelText('Acme Soft')).findByRole('button', { name: 'Forget these' }))
    expect(forget).not.toHaveBeenCalled()
    mine.mockResolvedValue({ accounts: [{ ...acme, memories: 0 }] })
    fireEvent.click(within(await screen.findByRole('dialog')).getByRole('button', { name: 'Forget these' }))
    await waitFor(() => expect(forget).toHaveBeenCalledWith('ws-acme'))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    await waitFor(() => expect(within(screen.getByLabelText('Acme Soft')).getByRole('button', { name: 'Forget these' })).toBeDisabled())
  })

  it('explains the two switches to the Admins of a shared account', async () => {
    vi.spyOn(orgMemoryApi, 'mine').mockResolvedValue({ accounts: [acme] })
    renderView(orgSnapshot('ADMIN'))
    expect(await screen.findByText('For Admins of Acme')).toBeInTheDocument()
  })

  it('says so when the person belongs to no shared account', async () => {
    vi.spyOn(orgMemoryApi, 'mine').mockResolvedValue({ accounts: [] })
    renderView()
    expect(await screen.findByText(/You do not belong to a shared account yet/)).toBeInTheDocument()
  })
})
