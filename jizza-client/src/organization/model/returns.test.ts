import { describe, expect, it } from 'vitest'
import { canHandBack, display, fieldError, initialValues, kindOf, listItems, missingRequired, toPayload, validate } from './returns'
import { jf } from './jobFixtures'

const fields = [
  jf('build_link', 'LINK'),
  jf('release_version'),
  jf('effort_days', 'NUMBER'),
  jf('known_limits', 'LONG_TEXT', false),
]

describe('field kinds', () => {
  it('reads the server\'s capitals and a blueprint\'s lower case alike, and falls back to text', () => {
    expect(kindOf({ type: 'LONG_TEXT' })).toBe('long_text')
    expect(kindOf({ type: 'text_list' })).toBe('text_list')
    expect(kindOf({ type: 'SOMETHING_NEW' })).toBe('text')
  })
})

describe('the returns form: required fields', () => {
  it('keeps Hand back off until every required field is filled', () => {
    expect(canHandBack(fields, {})).toBe(false)
    expect(missingRequired(fields, { build_link: 'https://x.test/b' }).map(f => f.key)).toEqual(['release_version', 'effort_days'])
    expect(canHandBack(fields, { build_link: 'https://x.test/b', release_version: 'v5', effort_days: '8' })).toBe(true)
  })

  it('does not need an optional field', () => {
    expect(validate(fields, { build_link: 'https://x.test/b', release_version: 'v5', effort_days: '8', known_limits: '' }, true)).toEqual({})
  })

  it('treats blank text as empty', () => {
    expect(validate(fields, { release_version: '   ' }, true).release_version).toBe('Fill in release version.')
  })

  it('does not ask for required fields when saving a draft, but still refuses a wrong one', () => {
    expect(validate(fields, { effort_days: 'lots' }, false)).toEqual({ effort_days: 'effort days must be a number.' })
    expect(validate(fields, {}, false)).toEqual({})
  })
})

describe('the returns form: types', () => {
  const one = (type: string, extra = {}) => jf('f', type, true, extra)
  it('numbers and money must be numbers', () => {
    expect(fieldError(one('NUMBER'), '8.5')).toBeNull()
    expect(fieldError(one('MONEY'), 'abc')).toMatch(/must be a number/)
    expect(fieldError(one('NUMBER'), '1e999')).toMatch(/must be a number/)
  })
  it('dates are real days written 2026-12-31', () => {
    expect(fieldError(one('DATE'), '2026-12-31')).toBeNull()
    expect(fieldError(one('DATE'), '2026-02-30')).toMatch(/must be a date/)
    expect(fieldError(one('DATE'), '31/12/2026')).toMatch(/must be a date/)
  })
  it('links start with http:// or https://', () => {
    expect(fieldError(one('LINK'), 'https://x.test')).toBeNull()
    expect(fieldError(one('LINK'), 'ftp://x.test')).toMatch(/https/)
    expect(fieldError(one('LINK'), `https://${'a'.repeat(2000)}`)).toMatch(/https/)
  })
  it('a choice is one of its choices', () => {
    const c = one('CHOICE', { choices: ['P1', 'P2'] })
    expect(fieldError(c, 'P1')).toBeNull()
    expect(fieldError(c, 'P9')).toBe('f must be one of: P1, P2.')
  })
  it('files and teams are ids', () => {
    expect(fieldError(one('FILE'), '3f2b8c1e-9d4a-4c52-8f7e-1a2b3c4d5e6f')).toBeNull()
    expect(fieldError(one('FILE'), 'report.pdf')).toMatch(/file you added/)
    expect(fieldError(one('UNIT'), 'engineering')).toMatch(/id of a team/)
  })
  it('a person needs a name, an email is optional', () => {
    expect(fieldError(one('PERSON'), 'Asha Rao')).toBeNull()
    expect(fieldError(one('PERSON'), 'Asha Rao <asha@x.test>')).toBeNull()
    expect(fieldError(one('PERSON'), '<asha@x.test>')).toMatch(/needs a name/)
  })
  it('a list holds at most 100 lines', () => {
    expect(fieldError(one('TEXT_LIST'), 'a\nb')).toBeNull()
    expect(fieldError(one('TEXT_LIST'), Array.from({ length: 101 }, (_, i) => `l${i}`).join('\n'))).toMatch(/up to 100/)
  })
})

describe('the payload', () => {
  it('sends only filled fields, in their types', () => {
    const all = [
      ...fields,
      jf('screens', 'MONEY', false), jf('tags', 'TEXT_LIST', false), jf('owner', 'PERSON', false),
    ]
    const payload = toPayload(all, {
      build_link: ' https://x.test/b ', release_version: 'v5', effort_days: '8', known_limits: '', screens: '1200.5', tags: 'a\n\n b \n', owner: 'Asha Rao <asha@x.test>',
    })
    expect(payload).toEqual({
      build_link: 'https://x.test/b', release_version: 'v5', effort_days: 8, screens: 1200.5, tags: ['a', 'b'], owner: { name: 'Asha Rao', email: 'asha@x.test' },
    })
  })

  it('keeps the member a saved person named when it is left as it was, and sends a name for a changed one', () => {
    const person = [jf('reviewer', 'PERSON')]
    const saved = { reviewer: { userId: 'u-1', name: 'Asha Rao' } }
    expect(toPayload(person, initialValues(person, saved), saved)).toEqual(saved)
    expect(toPayload(person, { reviewer: 'Someone Else' }, saved)).toEqual({ reviewer: { name: 'Someone Else' } })
  })

  it('starts the form from a saved draft', () => {
    expect(initialValues(fields, { release_version: 'v5', effort_days: 8 })).toEqual({ build_link: '', release_version: 'v5', effort_days: '8', known_limits: '' })
  })

  it('splits a list into trimmed lines', () => {
    expect(listItems(' a \n\nb')).toEqual(['a', 'b'])
  })
})

describe('reading a value back', () => {
  it('shows a dash for nothing, rupees for money, commas for a list, a name for a person', () => {
    expect(display({ type: 'TEXT' }, null)).toBe('—')
    expect(display({ type: 'MONEY' }, 125000)).toBe('₹1,25,000')
    expect(display({ type: 'TEXT_LIST' }, ['a', 'b'])).toBe('a, b')
    expect(display({ type: 'PERSON' }, { name: 'Asha', email: 'a@x.test' })).toBe('Asha <a@x.test>')
  })
})
