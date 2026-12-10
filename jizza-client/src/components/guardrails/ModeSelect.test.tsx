import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { ModeSelect } from './ModeSelect'
import { handsOff, ruleLabel } from './labels'

describe('"You do it"', () => {
  it('is offered after Never and picked apart from it', () => {
    const onHandOff = vi.fn()
    const onChange = vi.fn()
    render(<ModeSelect label="Send" value="DENY" handOff onChange={onChange} onHandOff={onHandOff} />)
    expect(screen.getByRole('radio', { name: 'You do it' })).toHaveAttribute('aria-checked', 'true')
    expect(screen.getByRole('radio', { name: 'Never' })).toHaveAttribute('aria-checked', 'false')
    fireEvent.click(screen.getByRole('radio', { name: 'Never' }))
    expect(onChange).toHaveBeenCalledWith('DENY')
  })

  it('is chosen with one click from another rule', () => {
    const onHandOff = vi.fn()
    render(<ModeSelect label="Send" value="ASK" onChange={() => {}} onHandOff={onHandOff} />)
    fireEvent.click(screen.getByRole('radio', { name: 'You do it' }))
    expect(onHandOff).toHaveBeenCalled()
  })

  it('is named apart from a plain Never', () => {
    expect(handsOff({ rule: 'DENY', limits: { handOff: true } })).toBe(true)
    expect(handsOff({ rule: 'ASK', limits: { handOff: true } })).toBe(false)
    expect(ruleLabel({ rule: 'DENY', limits: { handOff: true } })).toBe('You do it')
    expect(ruleLabel({ rule: 'DENY', limits: null })).toBe('Never')
  })
})
