import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import type { Recording } from '@/api/web'
import { RecordingReview } from './RecordingReview'

const recording: Recording = {
  id: 'r1', name: 'Invoices', status: 'review', deviceId: 'd1', startUrl: 'https://portal.example.com', stepCount: 3, updatedAt: '2026-01-01T00:00:00Z',
  steps: [
    { seq: 1, position: 1, deleted: false, step: { action: 'browser.open', label: 'Open portal', input: { url: 'https://portal.example.com' } } },
    { seq: 2, position: 2, deleted: false, step: { action: 'browser.setText', label: 'Set "Invoice number" to "INV-2041"', input: { text: 'INV-2041' } } },
    { seq: 3, position: 3, deleted: false, step: { action: 'browser.setText', label: 'Type password', input: {}, meta: { sensitive: true } } },
  ],
}

describe('RecordingReview', () => {
  it('deletes, moves and renames a step', () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={recording} onEdit={onEdit} />)
    fireEvent.click(screen.getAllByLabelText('Delete step')[1])
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'delete', seq: 2 }])
    fireEvent.click(screen.getAllByLabelText('Move down')[0])
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'move', seq: 1, toIndex: 1 }])
    fireEvent.click(screen.getAllByLabelText('Rename step')[0])
    fireEvent.change(screen.getByLabelText('Step name'), { target: { value: 'Open the portal' } })
    fireEvent.click(screen.getByRole('button', { name: 'Rename' }))
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'relabel', seq: 1, label: 'Open the portal' }])
  })

  it('makes a typed value an input with the value as its default', () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={recording} onEdit={onEdit} />)
    expect(screen.getAllByLabelText('Make this an input')).toHaveLength(2)
    fireEvent.click(screen.getAllByLabelText('Make this an input')[1])
    expect((screen.getByLabelText('Input name') as HTMLInputElement).value).toBe('invoiceNumber')
    fireEvent.click(screen.getByRole('button', { name: 'Make input' }))
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'map', seq: 2, field: 'text', input: { name: 'invoiceNumber', type: 'text', default: 'INV-2041' } }])
  })

  it('asks for a saved login on a password step and never offers it as an input', () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={recording} onEdit={onEdit} />)
    const login = screen.getByLabelText('Saved login')
    fireEvent.change(login, { target: { value: 'login-7' } })
    fireEvent.blur(login)
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'secret', seq: 3, secretRef: 'login-7' }])
  })

  it('shows a step on its page when the browser sent a page view', () => {
    const withViews: Recording = { ...recording, steps: [
      { seq: 1, position: 1, deleted: false, step: { action: 'browser.click', label: 'Click "Pay"', input: {}, meta: { preview: 'crop-1', pagePreview: 'page-1' } } },
      { seq: 2, position: 2, deleted: false, step: { action: 'browser.click', label: 'Click "Back"', input: {}, meta: { preview: 'crop-2' } } },
    ] }
    render(<RecordingReview recording={withViews} onEdit={vi.fn()} />)
    const buttons = screen.getAllByRole('button', { name: 'See on page' })
    expect(buttons).toHaveLength(1)
    fireEvent.click(buttons[0])
    const page = screen.getByAltText('The page with the element outlined') as HTMLImageElement
    expect(page.src).toContain('page-1')
  })
})

describe('RecordingReview checks, pop-ups, keys and tabs', () => {
  const recorded: Recording = {
    ...recording,
    steps: [
      { seq: 1, position: 1, deleted: false, step: { action: 'browser.handleDialog', label: 'Answer "Name the copy" with OK',
        input: { answer: 'accept', times: 'once', promptText: 'Q3 copy' }, meta: { dialog: { type: 'prompt', message: 'Name the copy' } } } },
      { seq: 2, position: 2, deleted: false, step: { action: 'browser.assert', label: 'Check Total',
        input: { check: 'text', text: '2,345', match: 'contains', soft: true, element: { label: 'Total', strategies: [] } } } },
      { seq: 3, position: 3, deleted: false, step: { action: 'browser.sendKeys', label: 'Press a shortcut', input: { keys: 'ControlOrMeta+K' } } },
      { seq: 4, position: 4, deleted: false, step: { action: 'browser.close', label: 'Close the receipt tab', input: { what: 'tab' } } },
      { seq: 5, position: 5, deleted: false, step: { action: 'browser.handleDialog', label: 'Answer "PIN" with OK',
        input: { answer: 'accept', times: 'once' }, secretRef: null,
        mappings: { promptText: { name: 'dialogAnswer', type: 'text', default: '', required: true } },
        meta: { sensitive: true, dialog: { type: 'prompt', message: 'PIN' } } } },
    ],
  }

  it('says what each step does', () => {
    render(<RecordingReview recording={recorded} onEdit={vi.fn()} />)
    const summaries = screen.getAllByTestId('step-summary').map(p => p.textContent)
    expect(summaries).toEqual([
      'Answers the prompt "Name the copy" with OK, typing "Q3 copy", before the step that opens it',
      'Checks that the text of Total contains "2,345"; if not, notes it and goes on',
      'Presses Ctrl (Cmd on a Mac)+K',
      'Closes this tab; the others stay open',
      'Answers the prompt "PIN" with OK, typing an answer asked on each run (it looked secret, so it was not kept), before the step that opens it',
    ])
  })

  it("makes a check's expected text and a pop-up's answer inputs, and asks no saved login for a secret answer", () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={recorded} onEdit={onEdit} />)
    expect(screen.queryByLabelText('Saved login')).toBeNull()
    expect(screen.queryByLabelText('Stop "dialogAnswer" being an input')).toBeNull()
    const offers = screen.getAllByLabelText('Make this an input')
    // The prompt's answer, the check's text, the keys, and the secret answer (to rename it).
    expect(offers).toHaveLength(4)
    fireEvent.click(offers[0])
    expect((screen.getByLabelText('Input name') as HTMLInputElement).value).toBe('nameTheCopy')
    fireEvent.click(screen.getByRole('button', { name: 'Make input' }))
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'map', seq: 1, field: 'promptText', input: { name: 'nameTheCopy', type: 'text', default: 'Q3 copy' } }])
    fireEvent.click(screen.getAllByLabelText('Make this an input')[1])
    fireEvent.change(screen.getByLabelText('Input name'), { target: { value: 'expectedTotal' } })
    fireEvent.click(screen.getByRole('button', { name: 'Make input' }))
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'map', seq: 2, field: 'text', input: { name: 'expectedTotal', type: 'text', default: '2,345' } }])
  })
})

describe('RecordingReview list choices', () => {
  it('makes the recorded choices inputs in one go', () => {
    const onEdit = vi.fn()
    render(<RecordingReview onEdit={onEdit} recording={{
      ...recording,
      steps: [
        { seq: 1, position: 1, deleted: false, step: { action: 'browser.clickItem', label: 'Choose "Scene" in Recommended Movies', input: { item: 'Scene' }, meta: { list: { kind: 'text', count: 9, inputName: 'movie' } } } },
        { seq: 2, position: 2, deleted: false, step: { action: 'browser.clickItem', label: 'Choose the time "01:15 PM" in "Vijay Park"', input: { item: '01:15 PM', within: { item: 'Vijay Park' } }, meta: { list: { kind: 'time', inputName: 'time', withinInputName: 'cinema' } } } },
      ],
    }} />)
    expect(screen.getByText('list of 9')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'Make reusable' }))
    expect(onEdit).toHaveBeenLastCalledWith([
      { op: 'map', seq: 1, field: 'item', input: { name: 'movie', type: 'text', default: 'Scene' } },
      { op: 'map', seq: 2, field: 'item', input: { name: 'time', type: 'text', default: '01:15 PM' } },
      { op: 'map', seq: 2, field: 'within.item', input: { name: 'cinema', type: 'text', default: 'Vijay Park' } },
    ])
  })

  it('offers the browser\'s saved logins by name for a password step', () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={recording} onEdit={onEdit}
      logins={[{ id: 'login-7', name: 'Portal', description: 'portal.example.com' }]} />)
    const picker = screen.getByLabelText('Saved login') as HTMLSelectElement
    expect(picker.tagName).toBe('SELECT')
    expect(screen.getAllByRole('option', { name: 'Portal (portal.example.com)' }).length).toBeGreaterThan(0)
    fireEvent.change(picker, { target: { value: 'login-7' } })
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'secret', seq: 3, secretRef: 'login-7' }])
  })

  it('lets a username box type the username of a saved login', () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={recording} onEdit={onEdit}
      logins={[{ id: 'login-7', name: 'Portal', description: 'portal.example.com' }]} />)
    const picker = screen.getByLabelText('Username from saved login') as HTMLSelectElement
    fireEvent.change(picker, { target: { value: 'login-7' } })
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'secret', seq: 2, secretRef: 'login-7' }])
    fireEvent.change(picker, { target: { value: '' } })
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'secret', seq: 2, secretRef: null }])
  })

  it('shows a grouped-buttons step as one of its buttons, with its choice as an input', () => {
    const onEdit = vi.fn()
    render(<RecordingReview recording={{ ...recording, steps: [
      { seq: 1, position: 1, deleted: false, step: { action: 'browser.clickOneOf', label: 'Choose Language "English"',
        input: { item: 'English', options: [{ name: 'हिंदी' }, { name: 'English' }] },
        meta: { list: { title: 'Language', count: 2, named: true, options: ['हिंदी', 'English'] } } } },
    ] }} onEdit={onEdit} />)
    expect(screen.getByText('one of 2 buttons: Language')).toBeTruthy()
    expect(screen.getByLabelText('Make this an input')).toBeTruthy()
  })

  it('says so when the browser has no saved login yet', () => {
    render(<RecordingReview recording={recording} onEdit={vi.fn()} logins={[]} />)
    expect(screen.getByText(/No saved logins in this browser yet/)).toBeTruthy()
  })

  describe('recorder Phase 2', () => {
    const element = { label: 'Fare', strategies: [{ by: 'css', value: '#fare' }] }
    const phase2: Recording = {
      ...recording, steps: [
        { seq: 1, position: 1, deleted: false, step: { action: 'browser.getText', label: 'Read Fare', input: { element }, meta: { variable: 'fare', readAs: { as: 'money' } } } },
        { seq: 2, position: 2, deleted: false, step: { action: 'flow.if', label: 'Only if "Fare" is at most 3000',
          input: { when: 'check', timeoutMs: 3000, check: { check: 'number', compare: 'lte', number: 3000, element } } } },
        { seq: 3, position: 3, deleted: false, step: { action: 'browser.setText', label: 'Set Amount', input: { text: '2345' }, meta: { note: 'The site wants the fare again' } } },
        { seq: 4, position: 4, deleted: false, step: { action: 'flow.endIf', label: 'End', input: {} } },
        { seq: 5, position: 5, deleted: false, step: { action: 'flow.each', label: 'Repeat for each "Invoice"',
          input: { list: { itemCss: 'li.inv', element }, max: 25, inputName: 'item' }, meta: { list: { title: 'Invoice' } } } },
        { seq: 6, position: 6, deleted: false, step: { action: 'browser.clickItem', label: 'Choose Invoice "INV-1"', input: { itemCss: 'li.inv', item: 'INV-1', element } } },
        { seq: 7, position: 7, deleted: false, step: { action: 'flow.endEach', label: 'End of loop', input: {} } },
        { seq: 8, position: 8, deleted: false, step: { action: 'browser.fillForm', label: 'Fill Booking', input: {}, disabled: true, meta: { tooLarge: true } } },
      ],
    }

    it('shows a loop as a block whose most items can be changed, and its list choice as each item', () => {
      const onEdit = vi.fn()
      render(<RecordingReview recording={phase2} onEdit={onEdit} />)
      expect(screen.getByText(/Goes through the "Invoice" list one item at a time, at most 25 items/)).toBeInTheDocument()
      expect(screen.getByText('each item in turn')).toBeInTheDocument()
      const steps = screen.getAllByRole('listitem')
      const pick = steps.find(li => li.textContent?.includes('Choose Invoice'))!
      expect(pick.style.marginLeft).toBe('1.25rem')
      // Each item is chosen in turn, so it is not offered as an input.
      expect(pick.querySelector('[aria-label="Make this an input"]')).toBeNull()
      const most = screen.getByLabelText('Most items')
      fireEvent.change(most, { target: { value: '40' } })
      fireEvent.blur(most)
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'update', seq: 5, patch: { max: 40 } }])
    })

    it('shows a condition on a number and lets it be changed', () => {
      const onEdit = vi.fn()
      render(<RecordingReview recording={phase2} onEdit={onEdit} />)
      expect(screen.getByText('The steps inside run only if the number in Fare is at most 3000')).toBeInTheDocument()
      fireEvent.click(screen.getByRole('button', { name: 'Change what it checks' }))
      fireEvent.change(screen.getByLabelText('Compare'), { target: { value: 'lt' } })
      fireEvent.change(screen.getByLabelText('Number'), { target: { value: '2500' } })
      fireEvent.click(screen.getByRole('button', { name: 'Save' }))
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'update', seq: 2, patch: { check: { check: 'number', element, compare: 'lt', number: 2500 } } }])
      fireEvent.click(screen.getByRole('button', { name: 'Change what it checks' }))
      fireEvent.change(screen.getByLabelText('What it checks'), { target: { value: 'text' } })
      fireEvent.change(screen.getByLabelText('Expected text'), { target: { value: 'AVAILABLE' } })
      fireEvent.click(screen.getByRole('button', { name: 'Save' }))
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'update', seq: 2, patch: { check: { check: 'text', element, text: 'AVAILABLE', match: 'contains' } } }])
    })

    it('names the value a Read text step reads', () => {
      const onEdit = vi.fn()
      render(<RecordingReview recording={phase2} onEdit={onEdit} />)
      fireEvent.click(screen.getByRole('button', { name: 'Named "fare"' }))
      const name = screen.getByLabelText('Value name')
      fireEvent.change(name, { target: { value: '2fare' } })
      expect(screen.getByText('Use letters, numbers and underscores, starting with a letter')).toBeInTheDocument()
      expect(screen.getByRole('button', { name: 'Save name' })).toBeDisabled()
      fireEvent.change(name, { target: { value: 'price' } })
      fireEvent.click(screen.getByRole('button', { name: 'Save name' }))
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'update', seq: 1, patch: { variable: 'price' } }])
    })

    it('takes a value from one read earlier instead of an input', () => {
      const onEdit = vi.fn()
      render(<RecordingReview recording={phase2} onEdit={onEdit} />)
      const amount = screen.getAllByRole('listitem').find(li => li.textContent?.includes('Set Amount'))!
      fireEvent.click(amount.querySelector('[aria-label="Make this an input"]')!)
      fireEvent.change(screen.getByLabelText('Where the value comes from'), { target: { value: 'earlier' } })
      expect(screen.getByLabelText('Value read earlier')).toHaveValue('fare')
      fireEvent.change(screen.getByLabelText('Use'), { target: { value: 'value' } })
      fireEvent.click(screen.getByRole('button', { name: 'Use this value' }))
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'map', seq: 3, field: 'text', input: { from: { variable: 'fare', key: 'value' } } }])
    })

    it('shows a note under its step and edits it', () => {
      const onEdit = vi.fn()
      render(<RecordingReview recording={phase2} onEdit={onEdit} />)
      expect(screen.getByTestId('step-note')).toHaveTextContent('Note: The site wants the fare again')
      fireEvent.click(screen.getByRole('button', { name: 'Edit note' }))
      fireEvent.change(screen.getByLabelText('Note'), { target: { value: 'Asked twice' } })
      fireEvent.click(screen.getByRole('button', { name: 'Save note' }))
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'note', seq: 3, note: 'Asked twice' }])
      fireEvent.click(screen.getAllByRole('button', { name: 'Add a note' })[0])
      fireEvent.change(screen.getByLabelText('Note'), { target: { value: 'Why: the fare' } })
      fireEvent.click(screen.getByRole('button', { name: 'Save note' }))
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'note', seq: 1, note: 'Why: the fare' }])
    })

    it('says a step was too large to keep and lets it be deleted', () => {
      const onEdit = vi.fn()
      render(<RecordingReview recording={{ ...phase2, sourceWorkflowId: 'w1' }} onEdit={onEdit} />)
      const big = screen.getAllByRole('listitem').find(li => li.textContent?.includes('Fill Booking'))!
      expect(big).toHaveTextContent('Too large to keep: record it again')
      expect(big.querySelector('[aria-label="Turn step on"]')).toBeNull()
      fireEvent.click(big.querySelector('[aria-label="Delete step"]')!)
      expect(onEdit).toHaveBeenLastCalledWith([{ op: 'delete', seq: 8 }])
    })
  })

  it('says where an imported draft came from, and lets its turned-off steps be turned on', () => {
    const onEdit = vi.fn()
    const imported: Recording = { ...recording, deviceId: null, imported: { from: 'jizza', skipped: ['A step made in the builder (Notify me)'] }, steps: [
      { seq: 0, position: 0, deleted: false, step: { action: 'browser.click', label: 'Click "Inside"', disabled: true, input: {},
        meta: { imported: 'jizza', note: 'This step was inside a frame; pick its element again', preview: 'p1' } } },
      { seq: 1, position: 1, deleted: false, step: { action: 'browser.setText', label: 'Set Username', disabled: true, input: { text: '' },
        meta: { imported: 'jizza', loginName: 'Portal login', loginField: 'username' } } },
    ] }
    render(<RecordingReview recording={imported} onEdit={onEdit} />)
    expect(screen.getByRole('note', { name: 'Imported' })).toHaveTextContent(
      'Imported from a Jizza recording file. Not imported: A step made in the builder (Notify me).')
    expect(screen.getByText(/test each step before relying on it/)).toBeInTheDocument()
    expect(screen.getByTestId('step-note')).toHaveTextContent('inside a frame')
    expect(screen.getByTestId('login-hint')).toHaveTextContent('The file used the saved login “Portal login”: choose it, then turn the step on.')
    // No browser recorded it: no page views to show.
    expect(screen.queryByRole('button', { name: 'See on page' })).not.toBeInTheDocument()
    fireEvent.click(screen.getAllByLabelText('Turn step on')[0])
    expect(onEdit).toHaveBeenLastCalledWith([{ op: 'update', seq: 0, patch: { disabled: false } }])
  })

  it('offers no turning off for a plain recording', () => {
    render(<RecordingReview recording={recording} onEdit={vi.fn()} />)
    expect(screen.queryByLabelText('Turn step off')).not.toBeInTheDocument()
  })

  it('shows a step on a branch path under its step, with its path', () => {
    const withPath: Recording = {
      ...recording,
      steps: [
        ...recording.steps!.slice(0, 2),
        { seq: 4, position: 4, deleted: false, step: { action: 'browser.click', label: 'Click "OK"', input: {}, meta: { path: { parent: 2, value: 'Non Veg' } } } },
      ],
    }
    render(<RecordingReview recording={withPath} onEdit={vi.fn()} />)
    expect(screen.getByTestId('path-chip')).toHaveTextContent('Side path · Non Veg')
    expect(screen.getByText('3. Click "OK"').closest('li')).toHaveStyle({ marginLeft: '1.25rem' })
  })
})
