import { describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { RecordWithJizzaPage } from './RecordWithJizzaPage'
import { recordWithJizzaApi, webApi, type BrowserAgent, type RecordWithJizzaMedia, type Recording } from '@/api/web'

const media: RecordWithJizzaMedia = {
  recordingId: 'r1', status: 'ready', maxMinutes: 15, durationMs: 60000, videoBytes: 1024, segments: [], frames: [],
  suggestions: [{ id: 's1', idx: 0, name: 'Book a ticket', draftId: 'd1', status: 'open', stepCount: 3, flagCount: 0, addedCount: 0, unmappedCount: 0, inputs: [] }],
  leftOut: [],
}

const element = { label: 'x', strategies: [{ by: 'css', value: '#x' }] }

const draft: Recording = {
  id: 'd1', name: 'Book a ticket', status: 'review', deviceId: 'b1', stepCount: 3, updatedAt: '2026-12-04T00:00:00Z', source: 'jizza-suggestion',
  steps: [
    { seq: 0, position: 0, deleted: false, step: { action: 'browser.fillRows', version: 1, label: 'Fill a row for each passenger', input: {
      columns: [{ key: 'name', label: 'Name', kind: 'text', css: '.n' }, { key: 'food', label: 'Food preference', kind: 'select', css: '.f' }],
      rows: [{ name: 'A', food: 'Non Veg' }],
    }, meta: { url: 'https://example.test/passengers' } } },
    { seq: 1, position: 1, deleted: false, step: { action: 'browser.click', version: 2, label: 'Click "OK"', input: { element }, meta: { path: { parent: 0, field: 'food', value: 'Non Veg', on: 'popup' } } } },
    { seq: 2, position: 2, deleted: false, step: { action: 'browser.clickOneOf', version: 1, label: 'Choose passenger add-on', input: {
      options: [{ name: 'Insurance', element }, { name: 'No insurance', element }],
    }, meta: { url: 'https://example.test/addons' } } },
  ],
}

const chrome: BrowserAgent = { id: 'b1', workspaceId: null, name: 'My Chrome', online: true, family: 'chrome', version: '1', allowedSites: [], sessions: 1, lastSeenAt: null }

const recorded: Recording = {
  id: 'p9', name: 'Path for Choose passenger add-on', status: 'review', deviceId: 'b1', stepCount: 1, updatedAt: '2026-12-04T00:00:00Z',
  steps: [{ seq: 0, position: 0, deleted: false, step: { action: 'browser.click', version: 2, label: 'Click "Add nominee"', input: { element } } }],
}

function render() {
  vi.spyOn(recordWithJizzaApi, 'media').mockResolvedValue(media)
  vi.spyOn(webApi, 'getRecording').mockImplementation(async id => (id === 'p9' ? recorded : draft))
  return renderWithSnapshot(<Routes><Route path="/recordings/jizza/:id" element={<RecordWithJizzaPage />} /></Routes>, makeSnapshot(), '/recordings/jizza/r1?s=s1')
}

describe('RecordWithJizzaPage branch paths', () => {
  it('shows a path step under its step with its chip, and takes it off the path', async () => {
    const edit = vi.spyOn(webApi, 'editRecording').mockResolvedValue(draft)
    render()
    expect(await screen.findByText('Fill a row for each passenger')).toBeInTheDocument()
    // The step's paths are listed under it, indented, with the amber chip.
    const paths = screen.getByRole('list', { name: 'Path steps' })
    expect(within(paths).getByText('2. Click "OK"')).toBeInTheDocument()
    expect(within(paths).getByText('Side path · Food preference = Non Veg')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Step 2: Click "OK" (Side path · Food preference = Non Veg)' })).toBeInTheDocument()

    fireEvent.click(within(paths).getByText('2. Click "OK"'))
    expect(await screen.findByText(/On a path of step 1: Fill a row for each passenger/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Record a path/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Take off the path/ }))
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'path', seq: 1, path: null }]))
  })

  it('records a path for a choice in Chrome and attaches it to the step', async () => {
    vi.spyOn(webApi, 'browsers').mockResolvedValue([chrome])
    const start = vi.spyOn(webApi, 'startRecording').mockResolvedValue(recorded)
    const edit = vi.spyOn(webApi, 'editRecording').mockResolvedValue(draft)
    render()
    expect(await screen.findByText('Fill a row for each passenger')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /^Step 3:/ }))
    expect(await screen.findByText('Choose passenger add-on', { selector: 'p' })).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /Record a path/ }))
    const form = screen.getByRole('group', { name: 'Record a path' })
    const target = within(form).getByRole('combobox', { name: 'Path for' })
    expect([...target.querySelectorAll('option')].map(o => o.textContent)).toEqual(['Insurance', 'No insurance'])
    fireEvent.change(target, { target: { value: 'choice:Insurance' } })
    fireEvent.click(within(form).getByRole('button', { name: 'Record in Chrome' }))

    // The recording starts in the same Chrome, on the step's page.
    const record = await screen.findByRole('button', { name: /^Record$/ })
    await screen.findByRole('option', { name: 'My Chrome' })
    expect(screen.getByRole('textbox', { name: 'Start page' })).toHaveValue('https://example.test/addons')
    fireEvent.click(record)
    await waitFor(() => expect(start).toHaveBeenCalledWith({ deviceId: 'b1', url: 'https://example.test/addons', name: 'Path for Choose passenger add-on' }))

    fireEvent.click(await screen.findByRole('button', { name: 'Add steps to the path' }))
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'attachRecording', seq: 2, recordingId: 'p9', path: { choice: 'Insurance' } }]))
  })

  it('records a side path for a column of a form', async () => {
    vi.spyOn(webApi, 'browsers').mockResolvedValue([chrome])
    vi.spyOn(webApi, 'startRecording').mockResolvedValue(recorded)
    const edit = vi.spyOn(webApi, 'editRecording').mockResolvedValue(draft)
    render()
    fireEvent.click(await screen.findByRole('button', { name: /Record a path/ }))
    const form = screen.getByRole('group', { name: 'Record a path' })
    fireEvent.change(within(form).getByRole('combobox', { name: 'Path for' }), { target: { value: 'field:food' } })
    fireEvent.change(within(form).getByRole('combobox', { name: 'Path value' }), { target: { value: 'Non Veg' } })
    fireEvent.click(within(form).getByRole('button', { name: 'Record in Chrome' }))
    await screen.findByRole('option', { name: 'My Chrome' })
    fireEvent.click(screen.getByRole('button', { name: /^Record$/ }))
    fireEvent.click(await screen.findByRole('button', { name: 'Add steps to the path' }))
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'attachRecording', seq: 0, recordingId: 'p9', path: { field: 'food', value: 'Non Veg', on: 'popup' } }]))
  })
})
