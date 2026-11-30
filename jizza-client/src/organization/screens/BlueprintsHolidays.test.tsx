import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, orgSnapshot } from '@/organization/model/fixtures'
import type { OrgHoliday, OrgSettings } from '@/organization/types'
import { BlueprintsSettings } from './BlueprintsSettings'

const settings: OrgSettings = {
  workspaceId: 'ws', enabledAt: '2026-11-30T09:00:00Z', jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: false,
  calendar: { tz: 'Asia/Kolkata', days: [1, 2, 3, 4, 5], start: '09:30', end: '18:30' },
  escalation: { queueUnclaimedPct: 25, reminderPct: 75, pastDuePct: 100, upPct: 150 },
}
const holiday = (id: string, day: string, name: string): OrgHoliday => ({ id, workspaceId: 'ws', day, name })

function open(holidays: OrgHoliday[], permissions = ['org_settings_manage']) {
  vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
  vi.spyOn(organizationApi, 'settings').mockResolvedValue(settings)
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView({ permissions }))
  const list = vi.spyOn(organizationApi, 'holidays').mockResolvedValue(holidays)
  renderWithSnapshot(<Routes><Route path="/settings/blueprints" element={<BlueprintsSettings />} /></Routes>, orgSnapshot('OWNER'), '/settings/blueprints')
  return { list }
}

afterEach(() => vi.restoreAllMocks())

describe('Settings > Blueprints: calendar and holidays', () => {
  it('shows the working calendar and the notice points, and says the holiday list starts empty', async () => {
    open([])
    expect(await screen.findByText(/Monday to Friday, 09:30 to 18:30 \(Asia\/Kolkata\)/)).toBeInTheDocument()
    expect(screen.getByRole('list', { name: 'Notice points' })).toHaveTextContent('Reminder to the holder: 75%')
    expect(await screen.findByText('No holidays yet.')).toBeInTheDocument()
  })

  it('lists holidays soonest first and removes one', async () => {
    const { list } = open([holiday('2', '2027-01-26', 'Republic Day'), holiday('1', '2026-12-25', 'Christmas')])
    const remove = vi.spyOn(organizationApi, 'removeHoliday').mockResolvedValue(undefined)
    await screen.findByRole('list', { name: 'Holidays' })
    expect(within(screen.getByRole('list', { name: 'Holidays' })).getAllByRole('listitem').map(r => r.textContent)).toEqual([
      expect.stringContaining('Christmas'), expect.stringContaining('Republic Day'),
    ])
    list.mockResolvedValue([holiday('2', '2027-01-26', 'Republic Day')])
    fireEvent.click(screen.getByRole('button', { name: 'Remove Christmas' }))
    await waitFor(() => expect(remove).toHaveBeenCalledWith('1'))
    await waitFor(() => expect(screen.queryByText('Christmas')).toBeNull())
  })

  it('adds a holiday with a day and a name', async () => {
    const { list } = open([])
    const add = vi.spyOn(organizationApi, 'addHoliday').mockResolvedValue(holiday('3', '2026-12-25', 'Christmas'))
    await screen.findByText('No holidays yet.')
    const button = screen.getByRole('button', { name: 'Add holiday' })
    expect(button).toBeDisabled()
    fireEvent.change(screen.getByLabelText('Day'), { target: { value: '2026-12-25' } })
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Christmas' } })
    list.mockResolvedValue([holiday('3', '2026-12-25', 'Christmas')])
    fireEvent.click(button)
    await waitFor(() => expect(add).toHaveBeenCalledWith({ day: '2026-12-25', name: 'Christmas' }))
    expect(await screen.findByText(/Christmas on .* added/)).toBeInTheDocument()
  })

  it('does not let a day be listed twice', async () => {
    open([holiday('1', '2026-12-25', 'Christmas')])
    await screen.findByRole('list', { name: 'Holidays' })
    fireEvent.change(screen.getByLabelText('Day'), { target: { value: '2026-12-25' } })
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Again' } })
    expect(screen.getByText('That day is already on the list.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add holiday' })).toBeDisabled()
  })

  it('shows the list but no add or remove to someone without the settings permission', async () => {
    open([holiday('1', '2026-12-25', 'Christmas')], ['org_tree_view'])
    await screen.findByRole('list', { name: 'Holidays' })
    await screen.findByText(/Only people who manage the organization’s settings can change the holidays/)
    expect(screen.queryByRole('button', { name: 'Add holiday' })).toBeNull()
    expect(screen.queryByRole('button', { name: /^Remove/ })).toBeNull()
  })
})
