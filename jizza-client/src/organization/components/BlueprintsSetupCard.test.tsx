import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { orgSnapshot } from '@/organization/model/fixtures'
import { BlueprintsSetupCard } from './BlueprintsSetupCard'

const page = (family = false) => (
  <Routes>
    <Route path="/" element={<BlueprintsSetupCard family={family} />} />
    <Route path="/blueprints/templates" element={<p>Templates page</p>} />
  </Routes>
)

describe('BlueprintsSetupCard', () => {
  afterEach(() => vi.restoreAllMocks())

  it('turns Blueprints on and opens Templates for an Owner of a new organization', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    const enable = vi.spyOn(organizationApi, 'enable').mockResolvedValue({} as never)
    const owner = orgSnapshot('OWNER')
    renderWithSnapshot(page(), { ...owner, permissions: [...owner.permissions, 'org_templates_install'] })
    fireEvent.click(await screen.findByRole('button', { name: 'Turn on and choose a template' }))
    await waitFor(() => expect(enable).toHaveBeenCalled())
    expect(await screen.findByText('Templates page')).toBeInTheDocument()
  })

  it('is offered in a Family account too', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: false })
    renderWithSnapshot(page(true), makeSnapshot('FAMILY', 'OWNER', { permissions: ['members_view', 'org_settings_manage', 'org_templates_install'] }))
    expect(await screen.findByText(/start from the Family template/)).toBeInTheDocument()
  })

  it('shows nothing once Blueprints is on, or to a role that cannot turn it on', async () => {
    const status = vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
    const { unmount } = renderWithSnapshot(page(), orgSnapshot('OWNER'))
    await waitFor(() => expect(status).toHaveBeenCalled())
    expect(screen.queryByText('Set up Blueprints')).not.toBeInTheDocument()
    unmount()
    status.mockResolvedValue({ server: true, organization: false })
    renderWithSnapshot(page(), orgSnapshot('USER'))
    await waitFor(() => expect(status).toHaveBeenCalledTimes(2))
    expect(screen.queryByText('Set up Blueprints')).not.toBeInTheDocument()
  })
})
