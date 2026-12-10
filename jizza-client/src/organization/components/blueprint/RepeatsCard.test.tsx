import { afterEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes } from 'react-router-dom'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { organizationApi } from '@/api/organization'
import { renderWithSnapshot } from '@/test/utils'
import { accessView, orgSnapshot } from '@/organization/model/fixtures'
import type { BlueprintRepeat } from '@/organization/templateTypes'
import { RepeatsCard } from './RepeatsCard'
import { VersionsList } from './VersionsList'

const repeat: BlueprintRepeat = {
  id: 'r1', blueprintId: 'b1', title: 'Monthly bills', startValues: {}, fromSeatId: 's-ceo', fromSeatTitle: 'CEO', fromHolder: 'Asha Rao',
  schedule: { every: 'monthly', day: 1 }, nextAt: '2026-12-01T04:00:00Z', on: true, lastPostedAt: null, templateOrigin: null, createdAt: '2026-01-01T00:00:00Z',
}

function open(list: BlueprintRepeat[]) {
  vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: true, organization: true })
  vi.spyOn(organizationApi, 'access').mockResolvedValue(accessView())
  vi.spyOn(organizationApi, 'repeats').mockResolvedValue(list)
  renderWithSnapshot(
    <Routes><Route path="/" element={<RepeatsCard blueprintId="b1" published startForm={[{ key: 'amount', label: 'Amount', type: 'text', required: true }]} />} /></Routes>,
    orgSnapshot('OWNER'), '/')
}

afterEach(() => vi.restoreAllMocks())

describe('RepeatsCard', () => {
  it('lists a repeat with its schedule, role and holder, and switches it off', async () => {
    open([repeat])
    const update = vi.spyOn(organizationApi, 'updateRepeat').mockResolvedValue({ ...repeat, on: false })
    expect(await screen.findByText(/On the 1st of every month, from CEO \(Asha Rao\)/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('switch', { name: 'Monthly bills on' }))
    await waitFor(() => expect(update).toHaveBeenCalled())
    expect(update.mock.calls[0][2].on).toBe(false)
  })

  it('adds a repeat from one of the caller’s own roles, off until its required value is filled', async () => {
    open([])
    const create = vi.spyOn(organizationApi, 'createRepeat').mockResolvedValue(repeat)
    expect(await screen.findByText('No repeats yet.')).toBeInTheDocument()
    fireEvent.click(await screen.findByRole('button', { name: 'New repeat' }))
    fireEvent.change(screen.getByLabelText('Title of each job'), { target: { value: 'Pay rent' } })
    expect(screen.getByRole('option', { name: 'CEO in Acme Soft' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('switch', { name: 'Switched on' }))
    expect(screen.getByRole('note')).toHaveTextContent('Fill in amount')
    expect(screen.getByRole('button', { name: 'Save' })).toBeDisabled()
    fireEvent.change(screen.getByLabelText(/^Amount/), { target: { value: '500' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save' }))
    await waitFor(() => expect(create).toHaveBeenCalled())
    expect(create.mock.calls[0][1]).toMatchObject({ title: 'Pay rent', fromSeatId: 's-ceo', on: true, startValues: { amount: '500' }, schedule: { every: 'monthly', day: 1 } })
  })
})

describe('VersionsList running jobs', () => {
  const v = (version: number, runningJobs: number | null | undefined) =>
    ({ version, publishedAt: '2026-01-01T00:00:00Z', publishedByName: null, checkReport: null, runningJobs }) as never

  it('shows how many jobs run on each version to a person who may edit', () => {
    renderWithSnapshot(<VersionsList versions={[v(1, 0), v(2, 3)]} current={2} />, orgSnapshot('OWNER'), '/')
    expect(screen.getByRole('columnheader', { name: 'Running jobs on it' })).toBeInTheDocument()
    expect(screen.getByText('3')).toBeInTheDocument()
  })

  it('leaves the column out when the server does not say', () => {
    renderWithSnapshot(<VersionsList versions={[v(1, undefined)]} current={1} />, orgSnapshot('OWNER'), '/')
    expect(screen.queryByRole('columnheader', { name: 'Running jobs on it' })).not.toBeInTheDocument()
  })
})
