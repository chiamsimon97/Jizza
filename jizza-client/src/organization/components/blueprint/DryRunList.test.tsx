import { describe, expect, it } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { dryResult, dryStep } from '@/organization/model/dryrunFixtures'
import { DryRunList } from './DryRunList'

describe('DryRunList', () => {
  it('names the person for a step, with the team, the why and the working hours', () => {
    render(<DryRunList result={dryResult({ steps: [dryStep('ba', 'BA', { why: 'Holds the Business Analyst seat.' })] })} />)
    const item = screen.getByRole('listitem', { name: '1. BA' })
    expect(within(item).getByText('Rohit Bansal')).toBeInTheDocument()
    expect(within(item).getByText('· Product')).toBeInTheDocument()
    expect(within(item).getByText('Holds the Business Analyst seat.')).toBeInTheDocument()
    expect(within(item).getByText('8 working hours')).toBeInTheDocument()
  })

  it('says a queue is a queue and nobody is nobody, in words', () => {
    render(<DryRunList result={dryResult({ steps: [
      dryStep('ui', 'UI', { assignee: 'the queue', assigneeKind: 'queue', unit: 'Design', why: 'Shared queue.' }),
      dryStep('qa', 'QA', { assignee: 'nobody', assigneeKind: 'none', unit: null, why: null }),
    ] })} />)
    expect(screen.getByText('The shared queue of Design')).toBeInTheDocument()
    expect(screen.getByText('Nobody can take it yet')).toBeInTheDocument()
  })

  it('shows a vacant-seat badge and an acting-for badge', () => {
    render(<DryRunList result={dryResult({ steps: [
      dryStep('a', 'A', { badge: 'vacant seat for Kavya' }), dryStep('b', 'B', { badge: 'acting for Ravi Kumar' }),
    ] })} />)
    expect(screen.getByText('Vacant seat for Kavya')).toBeInTheDocument()
    expect(screen.getByText('Acting for Ravi Kumar')).toBeInTheDocument()
  })

  it('shows what a step needs and has, and what it is missing', () => {
    render(<DryRunList result={dryResult({ steps: [dryStep('a', 'A', { needsMet: ['what'], needsMissing: ['budget', 'owner'] })] })} />)
    expect(screen.getByText(/Needs, and has:/)).toHaveTextContent('what')
    const missing = screen.getByText('Missing:').parentElement!
    expect(missing).toHaveTextContent('budget, owner')
    expect(missing).toHaveTextContent('No earlier step returns them')
  })

  it('indents the steps of a team blueprint under its step', () => {
    const child = [dryStep('c1', 'Plan', { assignee: 'Meera Joshi' }), dryStep('c2', 'Build', { assignee: 'Dev Patel' })]
    render(<DryRunList result={dryResult({ steps: [dryStep('eng', 'Engineering', { teamBlueprint: 'Engineering delivery', childSteps: child })] })} />)
    expect(screen.getByText(/Opens the team blueprint “Engineering delivery”/)).toBeInTheDocument()
    const nested = screen.getByRole('list', { name: 'Steps of Engineering delivery' })
    expect(within(nested).getByRole('listitem', { name: '1.1 Plan' })).toHaveStyle({ marginLeft: '1.25rem' })
    expect(within(nested).getByText('Dev Patel')).toBeInTheDocument()
  })

  it('lists the hand-back coverage, flags a required field nothing fills, and gives the estimate', () => {
    render(<DryRunList result={dryResult({
      steps: [dryStep('a', 'A')],
      coverage: [
        { key: 'prd', label: 'PRD link', required: true, covered: true, by: 'BA' },
        { key: 'rel', label: 'Release version', required: true, covered: false, by: null },
        { key: 'note', label: 'Notes', required: false, covered: false, by: null },
      ],
      estimateWorkingDays: 3.5, estimatePath: ['BA', 'UI', 'QA'],
    })} />)
    const cov = screen.getByRole('region', { name: 'Hand-back coverage' })
    expect(within(cov).getByText(/filled by BA/)).toBeInTheDocument()
    expect(within(cov).getByText(/nothing fills this/)).toBeInTheDocument()
    expect(within(cov).getByText(/left empty/)).toBeInTheDocument()
    expect(within(cov).getByText('1 required field is not filled on this run.')).toBeInTheDocument()
    const est = screen.getByRole('region', { name: 'Route estimate' })
    expect(est).toHaveTextContent('About 3.5 working days')
    expect(est).toHaveTextContent('BA → UI → QA')
  })

  it('says so when no clock is set, and when the pretend job did not reach the end', () => {
    render(<DryRunList result={dryResult({ steps: [dryStep('a', 'A')], estimateWorkingDays: null, estimatePath: [], complete: false })} />)
    expect(screen.getByText(/No clock is set on this route yet/)).toBeInTheDocument()
    expect(screen.getByText('The pretend job did not reach the end.')).toBeInTheDocument()
  })

  it('marks the step the pretend job is at', () => {
    render(<DryRunList current={1} result={dryResult({ steps: [dryStep('a', 'A'), dryStep('b', 'B'), dryStep('c', 'C')] })} />)
    expect(screen.getByRole('listitem', { name: '2. B' })).toHaveAttribute('aria-current', 'step')
    expect(screen.getByRole('listitem', { name: '1. A' })).not.toHaveAttribute('aria-current')
    expect(screen.getByText('The pretend job is here')).toBeInTheDocument()
  })
})
