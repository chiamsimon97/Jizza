import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Route, Routes, useLocation } from 'react-router-dom'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { meApi } from '@/api/me'
import { WorkspaceLinkGuard, withWorkspace } from './WorkspaceLinkGuard'

afterEach(() => vi.restoreAllMocks())

function Where() {
  const l = useLocation()
  return <p>at {l.pathname}{l.search}</p>
}

const page = (
  <Routes><Route path="*" element={<><WorkspaceLinkGuard /><Where /></>} /></Routes>
)

describe('a link for another account', () => {
  it('says which account it belongs to and switches, staying on the page', async () => {
    const snapshot = makeSnapshot('PERSONAL')
    const org = { id: 'org-1', type: 'ORGANIZATION' as const, name: 'Acme Soft', role: 'USER' as const }
    const withOrg = { ...snapshot, workspaces: [...snapshot.workspaces, org] }
    const sw = vi.spyOn(meApi, 'switchWorkspace').mockResolvedValue({ ...withOrg, activeWorkspace: org })
    renderWithSnapshot(page, withOrg, '/work/jobs/j1?ws=org-1')
    expect(screen.getByRole('alert')).toHaveTextContent('This link belongs to Acme Soft')
    fireEvent.click(screen.getByRole('button', { name: 'Switch to Acme Soft' }))
    await waitFor(() => expect(sw).toHaveBeenCalledWith('org-1'))
    expect(await screen.findByText('at /work/jobs/j1')).toBeInTheDocument()
  })

  it('shows nothing for a link of the active account', () => {
    const snapshot = makeSnapshot('PERSONAL')
    renderWithSnapshot(page, snapshot, `/home?ws=${snapshot.activeWorkspace.id}`)
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('is added only when the account is known', () => {
    expect(withWorkspace('/work/jobs/1', 'w')).toBe('/work/jobs/1?ws=w')
    expect(withWorkspace('/activity?job=1', 'w')).toBe('/activity?job=1&ws=w')
    expect(withWorkspace('/x', null)).toBe('/x')
  })
})
