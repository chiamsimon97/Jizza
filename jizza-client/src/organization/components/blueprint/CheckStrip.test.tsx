import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { ApiError } from '@/lib/api'
import { decodeGraph } from '@/organization/model/blueprint'
import { featureGraph, problem } from '@/organization/model/blueprintFixtures'
import { byStep, refusedProblems, whereOf } from '@/organization/model/checks'
import { CheckStrip } from './CheckStrip'

const graph = decodeGraph(featureGraph())
const warning = problem({
  severity: 'WARNING', code: 'wait_single', node: 'w1', field: null, path: null, message: '‘Wait for all’ waits for only one path, which is the same as no wait.',
})

describe('CheckStrip', () => {
  it('lists an error naming its step, its field and the path from Start, with the warnings under it', () => {
    render(<CheckStrip problems={[warning, problem()]} graph={graph} />)
    const list = screen.getByRole('list', { name: 'Check results' })
    const items = within(list).getAllByRole('listitem')
    // Errors first, whatever order the server sent.
    expect(items[0]).toHaveAttribute('data-severity', 'ERROR')
    expect(items[0]).toHaveTextContent('Error.')
    expect(items[0]).toHaveTextContent('Step: Hand back.')
    expect(items[0]).toHaveTextContent('Field: release_version.')
    expect(items[0]).toHaveTextContent('Path: Start, PM, Side by side, Wait for all, Engineering, Hand back.')
    expect(items[1]).toHaveAttribute('data-severity', 'WARNING')
    expect(items[1]).toHaveTextContent('Warning.')
    expect(list).not.toHaveTextContent('No publish errors')
  })

  it('says there are no publish errors when only warnings are left, and "not checked" before any check', () => {
    const { rerender } = render(<CheckStrip problems={[warning]} graph={graph} />)
    expect(screen.getByText(/No publish errors/)).toBeInTheDocument()
    rerender(<CheckStrip problems={[]} graph={graph} checked={false} />)
    expect(screen.getByText('Not checked yet.')).toBeInTheDocument()
  })

  it('shows "Publish blocked by contract errors" with an icon and words, not colour alone', () => {
    render(<CheckStrip problems={[problem()]} graph={graph} refused />)
    expect(screen.getByText('Publish blocked by contract errors')).toBeInTheDocument()
  })

  it('names a setting in plain words instead of a field when the problem is about the step’s own settings', () => {
    render(<CheckStrip graph={graph} problems={[problem({ code: 'target', node: 'eng', field: 'target', path: null, message: '‘Engineering’ has no valid target: choose who the work is for.' })]} />)
    const item = screen.getByRole('listitem')
    expect(item).toHaveTextContent('Step: Engineering.')
    expect(item).toHaveTextContent('Setting: Who it is for.')
    expect(item).not.toHaveTextContent('Field:')
  })

  it('shows how the draft is saving, and why it could not be', () => {
    const { rerender } = render(<CheckStrip problems={[]} graph={graph} save="saving" />)
    expect(screen.getByRole('status')).toHaveTextContent('Saving…')
    rerender(<CheckStrip problems={[]} graph={graph} save="error" saveError="The blueprint is too large to save." />)
    expect(screen.getByRole('status')).toHaveTextContent('Couldn’t save the draft')
    expect(screen.getByRole('alert')).toHaveTextContent('The blueprint is too large to save.')
  })

  it('goes to the step a problem is about, when that step is on the board', () => {
    const onGoTo = vi.fn()
    render(<CheckStrip problems={[problem({ node: 'eng' }), problem({ node: 'ghost', message: 'A step that is gone.' })]} graph={graph} onGoTo={onGoTo} />)
    expect(screen.getAllByRole('button', { name: /Go to step/ })).toHaveLength(1)
    fireEvent.click(screen.getByRole('button', { name: 'Go to step Engineering' }))
    expect(onGoTo).toHaveBeenCalledWith('eng')
  })
})

describe('check model', () => {
  it('puts problems by the step they are about, and says where one is in the words of the board', () => {
    const map = byStep([problem({ node: 'eng' }), warning, problem({ node: null })])
    expect([...map.keys()]).toEqual(['eng', 'w1'])
    expect(whereOf(problem({ node: 'ba', field: 'rule' }), graph)).toEqual({
      step: 'BA', field: null, path: 'Start, PM, Side by side, Wait for all, Engineering, Hand back',
    })
    expect(whereOf(problem({ node: null, field: null, path: null }), null)).toEqual({ step: null, field: null, path: null })
  })

  it('reads the problems of a refused publish from the 422 and nothing else', () => {
    const body = (status: number, extra: object) => new ApiError(status, { type: 'blueprint-check-failed', title: 'x', status, ...extra } as never)
    expect(refusedProblems(body(422, { problems: [problem()] }))).toEqual([problem()])
    expect(refusedProblems(body(422, {}))).toEqual([])
    expect(refusedProblems(body(409, { problems: [problem()] }))).toBeNull()
    expect(refusedProblems(new Error('x'))).toBeNull()
  })
})
