import { describe, expect, it } from 'vitest'
import type { CanvasNode } from '../canvasModel'
import { elementName, failSummary, moreSummary, plain, stepSummary, timingSummary } from './summary'
import { categoryOf } from './categories'
import { riskOf } from './risk'

const node = (type: CanvasNode['type'], config: Record<string, unknown> = {}, label = 'Step'): CanvasNode =>
  ({ id: 'n1', type, label, config, x: 0, y: 0 } as unknown as CanvasNode)

describe('step summary sentence', () => {
  it('says what a web step does, with the element and the browser', () => {
    const click = node('DEVICE_ACTION', { preset: 'web', action: 'browser.click', inputs: { element: { label: 'Search', strategies: [] } } })
    expect(stepSummary(click, { browserName: 'Chromium browser' })).toBe('Clicks “Search” in Chromium browser.')
    expect(stepSummary(node('DEVICE_ACTION', { preset: 'web', action: 'browser.click', target: 'sameBrowser' })))
      .toBe('Clicks an element (pick it under Target) in the same browser as earlier steps.')
    const type = node('DEVICE_ACTION', { preset: 'web', action: 'browser.setText', target: 'any', inputs: { value: '{{ input.from }}', element: { label: 'From' } } })
    expect(stepSummary(type)).toBe('Types “from” into “From” in any browser.')
    expect(stepSummary(node('DEVICE_ACTION', { preset: 'web', action: 'browser.open', inputs: { url: 'https://example.com' } }), { browserName: 'Ulaa' }))
      .toBe('Opens https://example.com in Ulaa.')
  })

  it('reads the values the engine reads for other steps', () => {
    expect(stepSummary(node('AGENT_STEP', { instruction: 'Summarise the invoices' }), { agentName: 'Kai' })).toBe('Asks Kai to summarise the invoices.')
    expect(stepSummary(node('HTTP_REQUEST', { method: 'GET', url: 'https://api.example.com/orders' }))).toBe('Sends a GET request to https://api.example.com/orders.')
    expect(stepSummary(node('HTTP_REQUEST'))).toBe('Calls a web address (no address yet).')
    expect(stepSummary(node('BRANCH', { condition: '{{ nodes.read.fare }} < 1500' }))).toBe('Goes the Yes way when fare < 1500, else the No way.')
    expect(stepSummary(node('JOIN', {}))).toBe('Waits for every path to arrive, 1 hour at most, then carries on.')
    expect(stepSummary(node('JOIN', { timeout: 'none' }))).toBe('Waits for every path to arrive, however long it takes, then carries on.')
    expect(stepSummary(node('WAIT', { duration: 'P2D' }))).toBe('Waits 2 days, then carries on.')
    expect(stepSummary(node('STORAGE', { action: 'set', key: 'last_id' }))).toBe('Remembers “last_id” for later runs.')
    expect(stepSummary(node('STORAGE', { key: 'last_id' }))).toBe('Reads “last_id”, kept from earlier runs.')
    expect(stepSummary(node('NOTIFY', { title: 'Booked', channel: 'both' }))).toBe('Sends you “Booked” in the app and by email.')
    expect(stepSummary(node('SWITCH', { cases: [{ id: 'case1', condition: 'x' }, { id: 'case2', condition: 'y' }] }))).toBe('Picks the first of 2 paths whose condition is true, else the Otherwise path.')
    expect(stepSummary(node('SET_VARIABLE', { variables: [{ name: 'a' }] }))).toBe('Keeps 1 value for later steps.')
    expect(stepSummary(node('DEVICE_ACTION', { action: 'system.ping', deviceName: 'Pixel' }), { actionTitle: 'Ping' })).toBe('Ping on Pixel.')
  })

  it('reads mapped values by their field name and shortens long text', () => {
    expect(plain('{{ nodes.read_order.customer.name }} paid')).toBe('name paid')
    expect(plain('x'.repeat(60), 10)).toBe(`${'x'.repeat(9)}…`)
    expect(elementName({ fingerprint: { text: 'Book now' } })).toBe('“Book now”')
    expect(elementName('{{ nodes.a.el }}')).toBe('a mapped element')
    expect(elementName(undefined)).toBe('')
  })
})

describe('folded section summaries', () => {
  it('sums up tries, the wait between them and a time limit', () => {
    expect(timingSummary({})).toBe('3 tries, 1 s apart')
    expect(timingSummary({ retry: { maxAttempts: 5, backoffMillis: 2500 } }, { timeLimitSeconds: 60 })).toBe('5 tries, 2.5 s apart · 1 min limit')
    expect(timingSummary({ retry: { maxAttempts: 1 } })).toBe('No retries')
    expect(timingSummary({}, { withTries: false, more: ['2 at a time'] })).toBe('2 at a time')
  })

  it('sums up what happens on failure and what More holds', () => {
    expect(failSummary({})).toBe("Ask me; if I don't answer, stop")
    expect(failSummary({ ifNoAnswer: 'skip' })).toBe("Ask me; if I don't answer, skip it")
    expect(failSummary({ onFailure: 'dead_letter', ifNoAnswer: 'skip' })).toBe('Stop the run')
    expect(moreSummary({ note: 'check fare', allowBack: true })).toBe('Has a note · can go back')
    expect(moreSummary({})).toBe('No note')
  })
})

describe('category and risk', () => {
  it('puts each step in its family', () => {
    expect(categoryOf(node('DEVICE_ACTION', { preset: 'web' }))).toBe('web')
    expect(categoryOf(node('DEVICE_ACTION'))).toBe('devices')
    expect(categoryOf(node('HTTP_REQUEST'))).toBe('apps')
    expect(categoryOf(node('STORAGE'))).toBe('data')
    expect(categoryOf(node('APPROVAL'))).toBe('people')
    expect(categoryOf(node('FOR_EACH'))).toBe('reuse')
    expect(categoryOf(node('JOIN'))).toBe('logic')
  })

  it('takes the risk from the catalog, the tool or the method', () => {
    expect(riskOf(node('DEVICE_ACTION', { preset: 'web' }), { actionType: 'UPDATE' })).toBe('UPDATE')
    expect(riskOf(node('MCP_TOOL', { tool: 'pay' }), { toolTyped: false })).toBe('MONEY')
    expect(riskOf(node('MCP_TOOL', {}), { toolTyped: false })).toBeUndefined()
    expect(riskOf(node('HTTP_REQUEST', { method: 'GET' }))).toBe('READ')
    expect(riskOf(node('HTTP_REQUEST'))).toBe('CREATE')
    expect(riskOf(node('AGENT_STEP'))).toBe('GUARD')
    expect(riskOf(node('SUB_WORKFLOW'))).toBe('CHILD')
    expect(riskOf(node('TRANSFORM'))).toBeUndefined()
  })
})
