import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { MEMBERS, orgSnapshot } from '@/organization/model/fixtures'
import type { AwayPreview, AwayView } from '@/organization/types'
import { AwayDialog } from './AwayDialog'

const none = (userId = 'user-1'): AwayView => ({ userId, name: 'Me', awayFrom: null, awayTo: null, standInUserId: null, standInName: null, moveUnstarted: false })

const preview = (extra: Partial<AwayPreview> = {}): AwayPreview => ({
  person: 'Me', standIn: 'Ravi Kumar',
  newStagesGoTo: [{ seatId: 's-ba', seat: 'Business Analyst, Product', unit: 'Product', goesTo: 'Ravi Kumar' }],
  couldMove: 2, startedStay: 1,
  gatesReturning: [{ jobId: 'j1', number: 'JOB-1042', stage: 'Approve', movesTo: 'Asha Rao' }],
  warnings: [], ...extra,
})

function open(props: { self?: boolean; current?: AwayView } = {}) {
  const self = props.self ?? true
  const person = self ? { userId: 'user-1', name: 'Me' } : { userId: 'u-ravi', name: 'Ravi Kumar' }
  const order: string[] = []
  const current = props.current ?? none(person.userId)
  vi.spyOn(organizationApi, 'myAway').mockResolvedValue(current)
  vi.spyOn(organizationApi, 'memberAway').mockResolvedValue(current)
  const previewCall = vi.spyOn(organizationApi, 'awayPreview').mockImplementation(async () => { order.push('preview'); return preview() })
  const setMine = vi.spyOn(organizationApi, 'setMyAway').mockImplementation(async () => { order.push('save'); return current })
  const setOther = vi.spyOn(organizationApi, 'setMemberAway').mockImplementation(async () => { order.push('save'); return current })
  const onDone = vi.fn()
  const onClose = vi.fn()
  renderWithSnapshot(<AwayDialog person={person} self={self} members={MEMBERS} onClose={onClose} onDone={onDone} />, orgSnapshot('OWNER'))
  return { previewCall, setMine, setOther, onDone, onClose, order }
}

const dates = async (from: string, to: string) => {
  await screen.findByLabelText('From')
  fireEvent.change(screen.getByLabelText('From'), { target: { value: from } })
  fireEvent.change(screen.getByLabelText(/^To \(last day away\)/), { target: { value: to } })
}

afterEach(() => vi.restoreAllMocks())

describe('AwayDialog', () => {
  it('asks for nothing from the server and cannot save until dates are chosen', async () => {
    const { previewCall } = open()
    await screen.findByLabelText('From')
    expect(screen.getByRole('button', { name: /Save the leave/ })).toBeDisabled()
    expect(screen.getByText(/Choose the first day to see what the leave will do/)).toBeInTheDocument()
    expect(previewCall).not.toHaveBeenCalled()
  })

  it('shows the preview before saving, and saves only after it', async () => {
    const { previewCall, setMine, order, onDone, onClose } = open()
    await dates('2026-12-01', '2026-12-12')
    fireEvent.change(screen.getByLabelText(/^Stand-in/), { target: { value: 'u-ravi' } })
    const region = await screen.findByRole('region', { name: 'What this leave will do' })
    expect(previewCall).toHaveBeenLastCalledWith({ awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-ravi' })
    expect(region).toHaveTextContent('Business Analyst, Product → Ravi Kumar')
    expect(region).toHaveTextContent('acting for Me')
    expect(region).toHaveTextContent('2 open stages not started yet could move')
    expect(region).toHaveTextContent('1 started stage stays')
    expect(region).toHaveTextContent('JOB-1042 Approve → Asha Rao')
    expect(setMine).not.toHaveBeenCalled()

    fireEvent.click(await screen.findByRole('button', { name: /Save the leave/ }))
    await waitFor(() => expect(setMine).toHaveBeenCalledTimes(1))
    expect(order.indexOf('preview')).toBeLessThan(order.indexOf('save'))
    expect(setMine).toHaveBeenCalledWith('ws-acme', { awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-ravi', moveUnstarted: false })
    await waitFor(() => expect(onDone).toHaveBeenCalledWith(expect.stringContaining('Ravi Kumar stands in')))
    expect(onClose).toHaveBeenCalled()
  })

  it('sends moveUnstarted when "Also move stages I have not started" is ticked, and says they will move', async () => {
    const { setMine } = open()
    await dates('2026-12-01', '2026-12-12')
    fireEvent.change(screen.getByLabelText(/^Stand-in/), { target: { value: 'u-ravi' } })
    const box = screen.getByRole('checkbox', { name: /Also move stages I have not started/ })
    expect(box).not.toBeChecked()
    fireEvent.click(box)
    const region = await screen.findByRole('region', { name: 'What this leave will do' })
    expect(region).toHaveTextContent('2 open stages not started yet will move to Ravi Kumar')
    fireEvent.click(await screen.findByRole('button', { name: /Save the leave/ }))
    await waitFor(() => expect(setMine).toHaveBeenCalledWith('ws-acme', expect.objectContaining({ moveUnstarted: true })))
  })

  it('previews again for new dates and keeps Save off while it does', async () => {
    const { previewCall } = open()
    await dates('2026-12-01', '2026-12-12')
    await screen.findByRole('region', { name: 'What this leave will do' })
    fireEvent.change(screen.getByLabelText(/^To \(last day away\)/), { target: { value: '2026-12-20' } })
    await waitFor(() => expect(previewCall).toHaveBeenLastCalledWith(expect.objectContaining({ awayTo: '2026-12-20' })))
    expect(await screen.findByRole('button', { name: /Save the leave/ })).toBeEnabled()
  })

  it('says what is wrong with the dates and does not preview them', async () => {
    const { previewCall } = open()
    await screen.findByLabelText('From')
    fireEvent.change(screen.getByLabelText(/^To \(last day away\)/), { target: { value: '2026-12-01' } })
    expect(screen.getByRole('alert')).toHaveTextContent('Say the day the leave starts.')
    fireEvent.change(screen.getByLabelText('From'), { target: { value: '2026-12-12' } })
    expect(screen.getByRole('alert')).toHaveTextContent('The leave can’t end before it starts.')
    expect(screen.getByRole('button', { name: /Save the leave/ })).toBeDisabled()
    expect(previewCall).not.toHaveBeenCalled()
  })

  it('shows the warnings of the preview in words', async () => {
    const { previewCall } = open()
    previewCall.mockResolvedValue(preview({ standIn: null, warnings: ['No stand-in: new stages for Business Analyst go to the head of the unit.'] }))
    await dates('2026-12-01', '')
    const warnings = await screen.findByRole('list', { name: 'Warnings' })
    expect(warnings).toHaveTextContent('Warning. No stand-in')
  })

  it('shows the leave that is set, and clears it with both dates empty', async () => {
    const { setMine, onDone } = open({ current: { ...none(), awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-ravi', standInName: 'Ravi Kumar', moveUnstarted: true } })
    expect(await screen.findByLabelText('From')).toHaveValue('2026-12-01')
    expect(screen.getByLabelText(/^Stand-in/)).toHaveValue('u-ravi')
    expect(screen.getByRole('checkbox', { name: /Also move stages/ })).toBeChecked()
    fireEvent.click(screen.getByRole('button', { name: 'Clear the leave' }))
    await waitFor(() => expect(setMine).toHaveBeenCalledWith('ws-acme', { awayFrom: null, awayTo: null, standInUserId: null, moveUnstarted: false }))
    await waitFor(() => expect(onDone).toHaveBeenCalledWith(expect.stringContaining('cleared')))
  })

  it('sets another person’s leave with their id, for someone with the seats permission', async () => {
    const { previewCall, setOther, setMine } = open({ self: false })
    expect(await screen.findByRole('dialog', { name: 'Out of office for Ravi Kumar' })).toBeInTheDocument()
    await dates('2026-12-01', '2026-12-12')
    const standIn = screen.getByLabelText(/^Stand-in/)
    expect(within(standIn).queryByRole('option', { name: 'Ravi Kumar' })).toBeNull()
    fireEvent.change(standIn, { target: { value: 'u-asha' } })
    await screen.findByRole('region', { name: 'What this leave will do' })
    expect(previewCall).toHaveBeenLastCalledWith({ userId: 'u-ravi', awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-asha' })
    fireEvent.click(await screen.findByRole('button', { name: /Save the leave/ }))
    await waitFor(() => expect(setOther).toHaveBeenCalledWith('u-ravi', { awayFrom: '2026-12-01', awayTo: '2026-12-12', standInUserId: 'u-asha', moveUnstarted: false }))
    expect(setMine).not.toHaveBeenCalled()
  })

  it('shows the reason when saving is refused', async () => {
    const { setMine } = open()
    setMine.mockRejectedValue(new Error('This person has no seat yet, so there is nothing to cover.'))
    await dates('2026-12-01', '2026-12-12')
    fireEvent.click(await screen.findByRole('button', { name: /Save the leave/ }))
    expect(await screen.findByText('This person has no seat yet, so there is nothing to cover.')).toBeInTheDocument()
  })
})
