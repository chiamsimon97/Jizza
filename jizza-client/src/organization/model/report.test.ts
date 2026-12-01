import { describe, expect, it } from 'vitest'
import { durationText, filledText, runsText } from './report'

describe('report wording', () => {
  it('says how long in plain words', () => {
    expect(durationText(10)).toBe('under an hour')
    expect(durationText(3600)).toBe('1 hour')
    expect(durationText(5 * 3600)).toBe('5 hours')
    expect(durationText(72 * 3600)).toBe('3 days')
    expect(durationText(-5)).toBe('under an hour')
  })
  it('counts the filled fields', () => {
    expect(filledText({ filled: 7, total: 8 })).toBe('7 of 8 fields filled')
    expect(filledText({ filled: 1, total: 1 })).toBe('1 of 1 field filled')
  })
  it('names repeated passes only', () => {
    expect(runsText(1)).toBe('')
    expect(runsText(3)).toBe('ran 3 times')
  })
})
