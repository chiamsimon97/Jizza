import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { jf } from '@/organization/model/jobFixtures'
import { ReturnsForm } from './ReturnsForm'

const FIELDS = [
  jf('build_link', 'LINK'),
  jf('effort_days', 'NUMBER'),
  jf('done_on', 'DATE', false),
  jf('area', 'CHOICE', true, { choices: ['Web', 'App'] }),
  jf('notes', 'LONG_TEXT', false),
  jf('tags', 'TEXT_LIST', false),
]

function setup(saved: Record<string, unknown> | null = null) {
  const onSaveDraft = vi.fn()
  const onHandBack = vi.fn()
  render(<ReturnsForm fields={FIELDS} saved={saved} busy={false} onSaveDraft={onSaveDraft} onHandBack={onHandBack} />)
  return { onSaveDraft, onHandBack }
}

describe('ReturnsForm', () => {
  it('draws each field for its type, marking the ones that are optional', () => {
    setup()
    expect(screen.getByLabelText('build link')).toHaveAttribute('type', 'url')
    expect(screen.getByLabelText('effort days')).toHaveAttribute('inputmode', 'decimal')
    expect(screen.getByLabelText(/done on/)).toHaveAttribute('type', 'date')
    expect(screen.getByLabelText('area').tagName).toBe('SELECT')
    expect(screen.getByLabelText(/notes/).tagName).toBe('TEXTAREA')
    expect(screen.getByLabelText(/tags/).tagName).toBe('TEXTAREA')
    expect(screen.getAllByText('(optional)')).toHaveLength(3)
  })

  it('keeps Hand back off until the required fields are filled, and names what is missing', () => {
    const { onHandBack } = setup()
    const hand = screen.getByRole('button', { name: 'Hand back' })
    expect(hand).toBeDisabled()
    expect(screen.getByText('Hand back stays off until every required return is filled: build link, effort days, area.')).toBeInTheDocument()
    fireEvent.change(screen.getByLabelText('build link'), { target: { value: 'https://x.test/b' } })
    fireEvent.change(screen.getByLabelText('effort days'), { target: { value: '8' } })
    expect(hand).toBeDisabled()
    fireEvent.change(screen.getByLabelText('area'), { target: { value: 'Web' } })
    expect(hand).toBeEnabled()
    fireEvent.click(hand)
    expect(onHandBack).toHaveBeenCalledWith({ build_link: 'https://x.test/b', effort_days: 8, area: 'Web' })
  })

  it('refuses a value of the wrong type, with the reason beside it', () => {
    setup()
    fireEvent.change(screen.getByLabelText('effort days'), { target: { value: 'eight' } })
    expect(screen.getByRole('alert')).toHaveTextContent('effort days must be a number.')
    fireEvent.change(screen.getByLabelText('build link'), { target: { value: 'x.test' } })
    expect(screen.getAllByRole('alert').map(a => a.textContent)).toContain('build link must be a link starting with https://.')
    expect(screen.getByRole('button', { name: 'Save draft' })).toBeDisabled()
  })

  it('saves a draft of whatever is filled, typed, without the required fields', () => {
    const { onSaveDraft } = setup()
    fireEvent.change(screen.getByLabelText(/tags/), { target: { value: 'a\n\nb ' } })
    fireEvent.change(screen.getByLabelText('effort days'), { target: { value: '2.5' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save draft' }))
    expect(onSaveDraft).toHaveBeenCalledWith({ effort_days: 2.5, tags: ['a', 'b'] })
  })

  it('starts from the draft the server holds', () => {
    setup({ build_link: 'https://x.test/b', effort_days: 3 })
    expect(screen.getByLabelText('build link')).toHaveValue('https://x.test/b')
    expect(screen.getByLabelText('effort days')).toHaveValue('3')
  })

  it('a stage with nothing to fill in is handed back with one click', () => {
    const onHandBack = vi.fn()
    render(<ReturnsForm fields={[]} saved={null} busy={false} onSaveDraft={vi.fn()} onHandBack={onHandBack} />)
    expect(screen.getByText(/nothing to fill in/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Hand back' }))
    expect(onHandBack).toHaveBeenCalledWith({})
  })
})
