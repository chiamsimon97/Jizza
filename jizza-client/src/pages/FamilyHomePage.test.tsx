import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { workspacesApi } from '@/api/workspaces'
import { organizationApi } from '@/api/organization'
import { FamilyHomePage } from './FamilyHomePage'

afterEach(() => vi.restoreAllMocks())

describe('FamilyHomePage', () => {
  it('shows the members, an open invitation and where health sharing is done', async () => {
    vi.spyOn(workspacesApi, 'members').mockResolvedValue([
      { id: 'm1', userId: 'u1', email: 'meera@example.com', role: 'OWNER', status: 'ACTIVE', joinedAt: '2026-11-01', you: true },
    ] as never)
    vi.spyOn(workspacesApi, 'invitations').mockResolvedValue([
      { id: 'i1', email: 'rohan@example.com', role: 'USER', status: 'PENDING', invitedByEmail: 'meera@example.com', createdAt: '', expiresAt: '', respondedAt: null },
    ] as never)
    vi.spyOn(organizationApi, 'status').mockRejectedValue(new Error('off'))
    renderWithSnapshot(<FamilyHomePage />, makeSnapshot('FAMILY', 'OWNER'))
    expect(await screen.findByText('meera@example.com')).toBeInTheDocument()
    expect(await screen.findByText('rohan@example.com')).toBeInTheDocument()
    expect(screen.getByText('Invited')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Health sharing' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /Manage/ })).toHaveAttribute('href', '/members')
  })

  it('sends any other account to its own home', async () => {
    renderWithSnapshot(<Routes><Route path="/family" element={<FamilyHomePage />} /><Route path="/home" element={<p>Home page</p>} /></Routes>,
      makeSnapshot('PERSONAL'), '/family')
    expect(await screen.findByText('Home page')).toBeInTheDocument()
  })
})
