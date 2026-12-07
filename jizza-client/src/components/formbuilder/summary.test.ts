import { describe, expect, it } from 'vitest'
import { newField, type FormField } from './formModel'
import { cardFact, fieldStatus, fieldSummary, fillsText, formStatus, formSummary, problemSection, valueKind } from './summary'

const f = (p: Partial<FormField>): FormField => ({ id: 'x', type: 'single_line', label: 'X', name: 'x', ...p })

describe('field summary', () => {
  it('reads an email field back', () => {
    expect(fieldSummary(f({ type: 'email', name: 'email', required: true }))).toBe('Asks for an email address. Must be answered. Saved as email.')
  })

  it('counts choices and says when there are none', () => {
    expect(fieldSummary(f({ type: 'dropdown', name: 'category', choices: ['Travel', 'Meals', ' '] })))
      .toBe('Asks people to pick one of 2 choices from a list. Optional. Saved as category.')
    expect(fieldSummary(f({ type: 'checkbox', choices: [] }))).toMatch(/no choices yet/)
  })

  it('says the currency and the limits', () => {
    expect(fieldSummary(f({ type: 'currency', name: 'amount', currency: 'INR', min: 1, required: true })))
      .toBe('Asks for an amount in INR, at least 1. Must be answered. Saved as amount.')
    expect(fieldSummary(f({ type: 'percent', min: 0, max: 100 }))).toMatch(/from 0% to 100%/)
  })

  it('reads calculations, notes and step fields', () => {
    expect(fieldSummary(f({ type: 'formula', name: 'withTax', formula: 'input.amount * 1.18' })))
      .toBe('Works out input.amount * 1.18 when the form is sent. People don’t fill it in. Saved as withTax.')
    expect(fieldSummary(f({ type: 'note', name: undefined }))).toMatch(/nothing to answer/)
    const bound = f({ type: 'multi_line', name: 'message', label: 'Message', binding: { workflowId: 'w', nodeId: 'n', path: ['message'], mode: 'template' } })
    expect(fieldSummary(bound, 'Tell finance')).toBe('Asks for a long answer that fills Message in Tell finance. Optional. Saved as message.')
    expect(fillsText(bound)).toBe('Message in its step')
    expect(cardFact(bound, 'Tell finance')).toBe('Fills Message in Tell finance')
  })
})

describe('status and problems', () => {
  it('puts the status in words', () => {
    expect(fieldStatus(f({}))).toEqual({ text: 'Ready', tone: 'ok' })
    expect(fieldStatus(f({ pending: true })).text).toBe('Suggested, not on the form yet')
    expect(fieldStatus(f({}), 'Add at least one choice.')).toEqual({ text: 'Add at least one choice', tone: 'bad' })
    expect(formStatus(true, true).text).toBe('Published · changes not saved')
    expect(formStatus(false, false).text).toBe('Draft, not published yet')
  })

  it('opens the section the problem is in', () => {
    expect(problemSection(f({ type: 'radio' }), 'Add at least one choice.')).toBe('answer')
    expect(problemSection(f({}), 'Another field is already saved as x.')).toBe('out')
    expect(problemSection(f({}))).toBeNull()
  })

  it('names value kinds', () => {
    expect(valueKind('currency')).toBe('A number')
    expect(valueKind('signature')).toMatch(/file/)
    expect(valueKind('checkbox')).toMatch(/list/)
  })
})

describe('form summary', () => {
  it('counts questions, not layout or suggestions', () => {
    const fields = [newField('email', []), newField('note', []), newField('formula', []), { ...newField('number', []), pending: true }]
    expect(formSummary(fields, true, ['Approve expense claim']))
      .toBe('Asks 1 question and works out 1 value. Published: anyone with the link can fill it in. Each response starts Approve expense claim.')
    expect(formSummary([], false, [])).toBe('Asks nothing yet. Not published yet, so only you can see it. No workflow starts from it yet.')
  })
})
