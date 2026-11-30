import { describe, expect, it } from 'vitest'
import { formOf, inputOf, sameForm, settingsProblems, validZone } from './settingsForm'
import type { OrgSettings } from '@/organization/types'

const settings: OrgSettings = { workspaceId: 'ws', enabledAt: null, jobPrefix: 'JOB', agentsMayRead: false, agentsMayRemember: true }

describe('settings form', () => {
  it('starts from the saved settings, or the defaults the server uses', () => {
    const f = formOf(settings)
    expect(f.days).toEqual([1, 2, 3, 4, 5])
    expect(f.upPct).toBe('150')
    expect(settingsProblems(f)).toEqual({})
    expect(sameForm(f, formOf(settings))).toBe(true)
  })

  it('refuses what the server refuses', () => {
    const f = formOf(settings)
    expect(settingsProblems({ ...f, days: [] }).days).toBeDefined()
    expect(settingsProblems({ ...f, start: '18:30', end: '09:30' }).hours).toBeDefined()
    expect(settingsProblems({ ...f, start: '9:30' }).hours).toBeDefined()
    expect(settingsProblems({ ...f, tz: 'Nowhere/Land' }).tz).toBeDefined()
    expect(settingsProblems({ ...f, jobPrefix: 'j' }).jobPrefix).toBeDefined()
    expect(settingsProblems({ ...f, jobPrefix: '1AB' }).jobPrefix).toBeDefined()
    expect(settingsProblems({ ...f, jobPrefix: 'ABCDEFGHI' }).jobPrefix).toBeDefined()
    expect(settingsProblems({ ...f, jobPrefix: 'IT2' })).toEqual({})
  })

  it('wants notice points that grow, within 1 to 1000', () => {
    const f = formOf(settings)
    expect(settingsProblems({ ...f, reminderPct: '100', pastDuePct: '100' }).escalation).toBeDefined()
    expect(settingsProblems({ ...f, queueUnclaimedPct: '80' }).escalation).toBeDefined()
    expect(settingsProblems({ ...f, upPct: '1001' }).escalation).toBeDefined()
    expect(settingsProblems({ ...f, upPct: 'abc' }).escalation).toBeDefined()
    expect(settingsProblems({ ...f, queueUnclaimedPct: '75' })).toEqual({})
  })

  it('knows a real time zone from a made-up one', () => {
    expect(validZone('Europe/London')).toBe(true)
    expect(validZone('')).toBe(false)
    expect(validZone('Mars/Base')).toBe(false)
  })

  it('builds the request body with numbers, sorted days and a trimmed prefix', () => {
    const body = inputOf({ ...formOf(settings), days: [5, 1, 3], jobPrefix: ' JOB ', reminderPct: '80' })
    expect(body.calendar.days).toEqual([1, 3, 5])
    expect(body.jobPrefix).toBe('JOB')
    expect(body.escalation.reminderPct).toBe(80)
    expect(body.membersAgentsMayRemember).toBe(true)
  })
})
