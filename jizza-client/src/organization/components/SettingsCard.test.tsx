import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, orgSnapshot } from '@/organization/model/fixtures'
import type { OrgSettings } from '@/organization/types'
import { SettingsCard } from './SettingsCard'

const settings: OrgSettings = {
  workspaceId: 'ws', enabledAt: null, jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: false,
  calendar: { tz: 'Asia/Kolkata', days: [1, 2, 3, 4, 5], start: '09:30', end: '18:30' },
  escalation: { queueUnclaimedPct: 25, reminderPct: 75, pastDuePct: 100, upPct: 150 },
}

function open(permissions: string[]) {
  vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions }))
  renderWithSnapshot(<Routes><Route path="/" element={<SettingsCard settings={settings} />} /></Routes>, orgSnapshot('OWNER'), '/')
}

afterEach(() => vi.restoreAllMocks())

describe('SettingsCard', () => {
  it('is read-only without org_settings_manage', async () => {
    open(['org_tree_view'])
    expect(await screen.findByText(/You can look at these but not change them/)).toBeInTheDocument()
    expect(screen.getByLabelText(/Job number prefix/)).toBeDisabled()
    expect(screen.queryByRole('button', { name: 'Save settings' })).not.toBeInTheDocument()
  })

  it('tells a bad value before sending, and saves a good one', async () => {
    open(['org_settings_manage'])
    const save = vi.spyOn(organizationApi, 'updateSettings').mockResolvedValue({ ...settings, jobPrefix: 'IT' })
    const prefix = await screen.findByLabelText(/Job number prefix/)
    await waitFor(() => expect(prefix).toBeEnabled())
    expect(screen.getByRole('button', { name: 'Save settings' })).toBeDisabled()
    fireEvent.change(prefix, { target: { value: 'I' } })
    expect(screen.getByRole('alert')).toHaveTextContent(/2 to 8 capital letters/)
    expect(screen.getByRole('button', { name: 'Save settings' })).toBeDisabled()
    fireEvent.change(prefix, { target: { value: 'it' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save settings' }))
    await waitFor(() => expect(save).toHaveBeenCalledTimes(1))
    expect(save.mock.calls[0][0].jobPrefix).toBe('IT')
    expect(await screen.findByText(/Saved/)).toBeInTheDocument()
  })

  it('refuses notice points that do not grow', async () => {
    open(['org_settings_manage'])
    const reminder = await screen.findByLabelText(/^Reminder/)
    await waitFor(() => expect(reminder).toBeEnabled())
    fireEvent.change(reminder, { target: { value: '100' } })
    expect(screen.getByRole('alert')).toHaveTextContent(/must grow/)
  })
})
