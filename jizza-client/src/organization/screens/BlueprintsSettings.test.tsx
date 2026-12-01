import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { ApiError } from '@/lib/api'
import { renderWithSnapshot } from '@/test/utils'
import { orgSnapshot } from '@/organization/model/fixtures'
import type { OrgSettings } from '@/organization/types'
import { BlueprintsSettings } from './BlueprintsSettings'

const settings: OrgSettings = { workspaceId: 'ws', enabledAt: '2026-11-30T09:00:00Z', jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: false }

function renderPage(role: 'OWNER' | 'USER' = 'OWNER') {
  return renderWithSnapshot(
    <Routes>
      <Route path="/settings/blueprints" element={<BlueprintsSettings />} />
      <Route path="/members" element={<p>members home</p>} />
    </Routes>, orgSnapshot(role), '/settings/blueprints')
}

afterEach(() => vi.restoreAllMocks())

describe('BlueprintsSettings', () => {
  it('turns Blueprints on for an Owner, and then shows it is on', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    const enable = vi.spyOn(organizationApi, 'enable').mockResolvedValue(settings)
    vi.spyOn(organizationApi, 'settings').mockResolvedValue(settings)
    renderPage()
    expect(await screen.findByText('Blueprints is not turned on for Acme')).toBeInTheDocument()
    status.mockResolvedValue({ server: true, organization: true })
    fireEvent.click(screen.getByRole('button', { name: 'Turn Blueprints on' }))
    await waitFor(() => expect(enable).toHaveBeenCalledTimes(1))
    expect(await screen.findByText('Blueprints is on')).toBeInTheDocument()
    expect(await screen.findByDisplayValue('JOB')).toBeInTheDocument()
  })

  it('shows the reason when turning it on fails', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    vi.spyOn(organizationApi, 'enable').mockRejectedValue(new ApiError(403, { type: 'about:blank', title: 'Forbidden', detail: 'Only an Owner or Admin can do that.', status: 403 }))
    renderPage()
    fireEvent.click(await screen.findByRole('button', { name: 'Turn Blueprints on' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Only an Owner or Admin can do that.')
  })

  it('does not offer the button to a role without the permission', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    renderPage('USER')
    expect(await screen.findByText(/Ask an Admin of Acme\./)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Turn Blueprints on' })).not.toBeInTheDocument()
  })

  it('shows nothing and goes home when the server switch is off', async () => {
    vi.spyOn(organizationApi, 'status').mockRejectedValue(new ApiError(404, { type: 'about:blank', title: 'Not Found', status: 404 }))
    renderPage()
    expect(await screen.findByText('members home')).toBeInTheDocument()
  })
})
