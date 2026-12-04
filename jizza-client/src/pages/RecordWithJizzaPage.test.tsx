import { describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { RecordWithJizzaPage } from './RecordWithJizzaPage'
import { recordWithJizzaApi, webApi, type RecordWithJizzaMedia, type Recording } from '@/api/web'

const media = (over: Partial<RecordWithJizzaMedia> = {}): RecordWithJizzaMedia => ({
  recordingId: 'r1', status: 'ready', maxMinutes: 15, durationMs: 252000, videoBytes: 31 * 1024 * 1024,
  segments: [{ idx: 0, startMs: 0, endMs: 252000, bytes: 1 }], frames: [],
  suggestions: [{ id: 's1', idx: 0, name: 'Submit a travel claim', draftId: 'd1', status: 'open', stepCount: 3, flagCount: 1, addedCount: 1, unmappedCount: 1, inputs: ['amount (number)'], fromMs: 4000, toMs: 90000 }],
  leftOut: [{ when: '3:58–4:12', what: 'Looked at the Dashboard.' }],
  expiresAt: '2026-12-11T00:00:00Z', ...over,
})

const base: Recording = { id: 'r1', name: 'Acme Claims', status: 'review', deviceId: 'b1', stepCount: 5, updatedAt: '2026-12-04T00:00:00Z', source: 'jizza', jizza: 'ready', steps: [] }

const draft = (steps: Recording['steps']): Recording => ({
  id: 'd1', name: 'Submit a travel claim', status: 'review', deviceId: 'b1', stepCount: 3, updatedAt: '2026-12-04T00:00:00Z', source: 'jizza-suggestion', steps,
})

const steps = (review: (string | undefined)[], unmappedDeleted = false): Recording['steps'] => [
  { seq: 0, position: 0, deleted: false, step: { action: 'browser.click', version: 2, label: 'Click "New claim"', input: { element: { label: 'New claim' } }, meta: { videoMs: 31000, review: review[0] as never, ai: { origin: 'recorded', why: 'Recorded click.', events: [0] } } } },
  { seq: 1, position: 1, deleted: false, step: { action: 'browser.setText', version: 1, label: 'Type the amount', input: { element: { label: 'Amount' }, text: '2345' }, mappings: { text: { name: 'amount', type: 'number' } }, meta: { videoMs: 44000, review: review[1] as never, ai: { origin: 'changed', why: 'An amount changes each time.', confidence: 'high', events: [1] } } } },
  { seq: 2, position: 2, deleted: unmappedDeleted, step: { action: 'browser.wait', version: 1, label: 'Not mapped: rotated the receipt', disabled: true, input: { for: 'time', ms: 0 }, meta: { ai: { origin: 'unmapped', unmapped: true, flag: 'Leave it out, or keep it as a note on the step before.' } } } },
]

function render(path: string) {
  return renderWithSnapshot(<Routes><Route path="/recordings/jizza/:id" element={<RecordWithJizzaPage />} /></Routes>, makeSnapshot(), path)
}

describe('RecordWithJizzaPage', () => {
  it('lists what Jizza suggested and what it left out, and nothing runs before approval', async () => {
    vi.spyOn(recordWithJizzaApi, 'media').mockResolvedValue(media())
    vi.spyOn(webApi, 'getRecording').mockResolvedValue(base)
    render('/recordings/jizza/r1')
    expect(await screen.findByText('Jizza found 1 workflow')).toBeInTheDocument()
    expect(screen.getByText('Submit a travel claim')).toBeInTheDocument()
    expect(screen.getByText('1 need you')).toBeInTheDocument()
    expect(screen.getByText(/Nothing runs until you approve it/)).toBeInTheDocument()
    expect(screen.getByText('Looked at the Dashboard.')).toBeInTheDocument()
  })

  it('says plainly why suggestions failed and offers the steps as a normal recording', async () => {
    vi.spyOn(recordWithJizzaApi, 'media').mockResolvedValue(media({ status: 'failed', suggestions: [], errorKind: 'budget', errorMessage: "Today's AI budget is used up. Try again after it resets." }))
    vi.spyOn(webApi, 'getRecording').mockResolvedValue(base)
    const analyse = vi.spyOn(recordWithJizzaApi, 'analyse').mockResolvedValue(media({ status: 'analysing', suggestions: [] }))
    render('/recordings/jizza/r1')
    expect(await screen.findByText(/AI budget is used up/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Review as a normal recording' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Try again/ }))
    await waitFor(() => expect(analyse).toHaveBeenCalledWith('r1'))
  })

  it('walks through the steps one at a time and approves only when each is decided', async () => {
    vi.spyOn(recordWithJizzaApi, 'media').mockResolvedValue(media())
    vi.spyOn(recordWithJizzaApi, 'frame').mockResolvedValue(new Blob())
    const get = vi.spyOn(webApi, 'getRecording').mockImplementation(async id => (id === 'r1' ? base : draft(steps([undefined, undefined]))))
    const edit = vi.spyOn(webApi, 'editRecording')
      .mockResolvedValueOnce(draft(steps(['accepted', undefined])))
      .mockResolvedValueOnce(draft(steps(['accepted', 'accepted'])))
      .mockResolvedValueOnce(draft(steps(['accepted', 'accepted'], true)))
    const save = vi.spyOn(webApi, 'saveRecording').mockResolvedValue({ workflowId: 'w9', version: 1 } as never)
    render('/recordings/jizza/r1?s=s1')

    expect(await screen.findByText('Click "New claim"')).toBeInTheDocument()
    expect(get).toHaveBeenCalledWith('d1')
    expect(screen.getByText('Step 1 of 3')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Approve workflow' })).toBeDisabled()

    fireEvent.click(screen.getByRole('button', { name: /Accept/ }))
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'accept', seq: 0 }]))
    expect(await screen.findByText('Type the amount')).toBeInTheDocument()
    expect(screen.getByText('Run input: amount')).toBeInTheDocument()
    expect(screen.getByText('Changed by Jizza')).toBeInTheDocument()

    fireEvent.keyDown(window, { key: 'a' })
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'accept', seq: 1 }]))
    expect(await screen.findByText('Not mapped: rotated the receipt')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Accept$/ })).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Leave it out' }))
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'delete', seq: 2 }]))

    await waitFor(() => expect(screen.getByRole('button', { name: 'Approve workflow' })).toBeEnabled())
    fireEvent.click(screen.getByRole('button', { name: 'Approve workflow' }))
    expect(screen.getByText(/2 accepted as suggested, 0 changed by you, 1 deleted/)).toBeInTheDocument()
    expect(screen.getByText(/no AI decides anything/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Approve and save' }))
    await waitFor(() => expect(save).toHaveBeenCalledWith('d1', { name: 'Submit a travel claim' }))
    expect(await screen.findByText(/Saved "Submit a travel claim"/)).toBeInTheDocument()
  })

  it('keeps an unmapped step as a note on the step before', async () => {
    vi.spyOn(recordWithJizzaApi, 'media').mockResolvedValue(media())
    vi.spyOn(recordWithJizzaApi, 'frame').mockResolvedValue(new Blob())
    vi.spyOn(webApi, 'getRecording').mockImplementation(async id => (id === 'r1' ? base : draft(steps(['accepted', 'accepted']))))
    const edit = vi.spyOn(webApi, 'editRecording').mockResolvedValue(draft(steps(['accepted', 'accepted'], true)))
    render('/recordings/jizza/r1?s=s1')
    fireEvent.click(await screen.findByRole('button', { name: /Step 3:/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Keep as a note' }))
    await waitFor(() => expect(edit).toHaveBeenCalledWith('d1', [{ op: 'note', seq: 1, note: 'Also: rotated the receipt' }, { op: 'delete', seq: 2 }]))
  })
})
