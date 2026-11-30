import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { HealthWarnings } from './HealthWarnings'

const warnings = [
  { code: 'vacant_seat', stage: 'BA', message: '\'BA\' goes to Business Analyst, which has no one in it yet (planned: Kavya).' },
  { code: 'nobody_may_start', stage: null, message: 'Nobody may start this blueprint yet.' },
]

describe('HealthWarnings', () => {
  it('shows each warning with an icon and the word Warning, its title and its message', () => {
    render(<HealthWarnings warnings={warnings} />)
    const list = screen.getByRole('list', { name: 'Health warnings' })
    const items = within(list).getAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(items[0]).toHaveTextContent('Warning. A seat on the route is vacant.')
    expect(items[0]).toHaveTextContent('planned: Kavya')
    expect(items[0]).toHaveTextContent('Stage: BA')
    expect(items[0].querySelector('svg')).not.toBeNull()
    expect(items[1]).toHaveTextContent('Nobody may start this blueprint')
  })

  it('says there are none, and that warnings never stop a publish', () => {
    render(<HealthWarnings warnings={[]} />)
    expect(screen.getByText(/No warnings/)).toBeInTheDocument()
    expect(screen.getByText(/never stop you from publishing/)).toBeInTheDocument()
  })

  it('after a publish says the warnings did not stop it, and shows no alert', () => {
    render(<HealthWarnings warnings={warnings} fromPublish />)
    expect(screen.getByText(/did not stop the publish/)).toBeInTheDocument()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('offers a retry when the check could not run, without an alarm', () => {
    const retry = vi.fn()
    render(<HealthWarnings warnings={undefined} error onRetry={retry} />)
    fireEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(retry).toHaveBeenCalled()
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('says it is checking while it loads', () => {
    render(<HealthWarnings warnings={undefined} loading />)
    expect(screen.getByRole('status')).toHaveTextContent('Checking')
  })
})
