import { describe, expect, it } from 'vitest'
import { whenInZone, zonedText } from './zone'

// 07:00 on Tue 1 Dec 2026 in Kolkata is 01:30 UTC.
const instant = '2026-12-01T01:30:00Z'
const o = { locale: 'en-GB' }

describe('zonedText', () => {
  it('shows the viewer’s time alone when the organization is in the same zone', () => {
    const t = zonedText(instant, { ...o, viewer: 'Asia/Kolkata', orgZone: 'Asia/Kolkata' })
    expect(t.local).toContain('07:00')
    expect(t.org).toBeNull()
    expect(t.text).toBe(t.local)
  })

  it('shows the viewer’s time alone when the zones differ by name but tell the same time', () => {
    const t = zonedText(instant, { ...o, viewer: 'UTC', orgZone: 'Etc/UTC' })
    expect(t.org).toBeNull()
  })

  it('puts the organization’s time beside the viewer’s when the zones differ', () => {
    const t = zonedText(instant, { ...o, viewer: 'UTC', orgZone: 'Asia/Kolkata' })
    expect(t.local).toContain('01:30')
    expect(t.org).toContain('07:00')
    expect(t.text).toContain('01:30')
    expect(t.text).toContain('07:00')
    expect(t.text).toContain('in the organization')
  })

  it('names the day when the organization is on another day', () => {
    const t = zonedText('2026-12-01T20:00:00Z', { ...o, viewer: 'America/New_York', orgZone: 'Asia/Kolkata' })
    expect(t.local).toContain('1 Dec')
    expect(t.text).toContain('2 Dec')
  })

  it('leaves out a zone it does not know, and an instant that is not one', () => {
    expect(zonedText(instant, { ...o, viewer: 'UTC', orgZone: 'Not/AZone' }).org).toBeNull()
    expect(zonedText('later', { viewer: 'UTC', orgZone: 'Asia/Kolkata' })).toEqual({ local: 'later', org: null, text: 'later' })
  })

  it('has nothing to say for no time', () => {
    expect(whenInZone(null)).toBe('')
    expect(whenInZone(instant, { ...o, viewer: 'UTC' })).toContain('01:30')
  })
})
