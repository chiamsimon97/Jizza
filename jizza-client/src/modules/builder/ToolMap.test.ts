import { describe, expect, it } from 'vitest'
import { valueInWords } from './ToolMap'
import { toolRole } from '../pages/DescribePage'

describe('tool map words', () => {
  it('says where a button value comes from', () => {
    expect(valueInWords('{{ row.tradingsymbol }}')).toBe('Tradingsymbol of the row')
    expect(valueInWords('{{form.qty}}')).toBe('the answer to Qty')
    expect(valueInWords('{{ filter.sector }}')).toBe('the page filter Sector')
    expect(valueInWords('SELL')).toBe('"SELL"')
  })

  it('names what a tool does', () => {
    const t = { name: 'x', label: 'X', description: null }
    expect(toolRole({ ...t, actionType: 'READ', reads: true })).toEqual({ reads: true, label: 'Shows data' })
    expect(toolRole({ ...t, actionType: 'MONEY', reads: false }).label).toBe('Moves money')
  })
})
