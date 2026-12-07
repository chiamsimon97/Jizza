import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { FieldSettings } from './FieldSettings'
import type { FormField } from './formModel'

const base = (p: Partial<FormField> = {}): FormField => ({ id: 'f1', type: 'dropdown', name: 'category', label: 'What was it for?', choices: ['Travel', 'Meals'], ...p })

function setup(field: FormField, extra: Partial<Parameters<typeof FieldSettings>[0]> = {}) {
  const onChange = vi.fn()
  render(<FieldSettings field={field} fields={[field]} forms={[]} onChange={onChange} onClose={() => {}} onRemove={() => {}} {...extra} />)
  return onChange
}

describe('FieldSettings', () => {
  it('shows the sections in order, with a summary and the status', () => {
    setup(base())
    const sections = screen.getAllByRole('region').map(r => r.getAttribute('aria-label'))
    expect(sections).toEqual(['Answer goes to', 'Question', 'Answer', 'Rules', 'Gives back', 'More'])
    expect(screen.getByTestId('panel-summary')).toHaveTextContent('Asks people to pick one of 2 choices from a list. Optional. Saved as category.')
    expect(screen.getByTestId('panel-status')).toHaveTextContent('Ready')
  })

  it('edits choices one box at a time and keeps them a list', () => {
    const onChange = setup(base())
    fireEvent.change(screen.getByRole('textbox', { name: 'Choice 2' }), { target: { value: 'Food' } })
    expect(onChange).toHaveBeenLastCalledWith({ choices: ['Travel', 'Food'] })
    fireEvent.click(screen.getByRole('button', { name: 'Add a choice' }))
    expect(onChange).toHaveBeenLastCalledWith({ choices: ['Travel', 'Meals', 'Option 3'] })
    fireEvent.click(screen.getByRole('button', { name: 'Remove choice 1' }))
    expect(onChange).toHaveBeenLastCalledWith({ choices: ['Meals'] })
  })

  it('folds the saved-as name under Gives back, and opens it for a name problem', () => {
    setup(base({ type: 'email', choices: undefined }), { problem: 'Another field is already saved as category.' })
    const out = screen.getByRole('region', { name: 'Gives back' })
    expect(within(out).getByRole('button', { expanded: true })).toBeInTheDocument()
    expect(within(out).getByRole('textbox', { name: 'Saved as' })).toHaveValue('category')
    expect(screen.getByRole('alert')).toHaveTextContent('Another field is already saved as category.')
  })

  it('sets Must be answered with a switch', () => {
    const onChange = setup(base({ type: 'single_line', choices: undefined }))
    fireEvent.click(screen.getByRole('switch', { name: 'Must be answered' }))
    expect(onChange).toHaveBeenLastCalledWith({ required: true })
  })

  it('offers Keep for a suggested field and names the step it fills', () => {
    const onKeep = vi.fn()
    const child: FormField = { id: 'c1', type: 'multi_line', name: 'message', label: 'Message', pending: true, binding: { workflowId: 'w', nodeId: 'n', path: ['message'], mode: 'template' } }
    const layout: FormField = { id: 'l1', type: 'step_layout', label: 'Tell finance', stepLabel: 'Tell finance', workflowName: 'Approve expense claim', children: [child] }
    render(<FieldSettings field={child} fields={[layout]} forms={[]} onChange={() => {}} onKeep={onKeep} onRemove={() => {}} />)
    expect(screen.getByTestId('destination')).toHaveTextContent('Message in Tell finance')
    expect(screen.getByTestId('panel-status')).toHaveTextContent('Suggested, not on the form yet')
    fireEvent.click(screen.getByRole('button', { name: /Keep on the form/ }))
    expect(onKeep).toHaveBeenCalled()
    expect(screen.queryByRole('button', { name: /Duplicate/ })).toBeNull()
  })

  it('gives a note only Question and More', () => {
    setup(base({ type: 'note', name: undefined, choices: undefined, content: 'Hello' }))
    expect(screen.getAllByRole('region').map(r => r.getAttribute('aria-label'))).toEqual(['Question', 'More'])
  })
})
