import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { ClockChip, StageBadge } from './parts'

const entered = '2026-12-01T00:00:00Z'
const due = '2026-12-01T10:00:00Z'
const at = (h: number) => Date.parse(entered) + h * 3_600_000

describe('ClockChip', () => {
  it('puts the organization’s time beside the viewer’s when the zones differ', () => {
    render(<ClockChip enteredAt={entered} dueAt={due} status="active" clock={{ now: at(1), orgZone: 'Pacific/Kiritimati', escalation: undefined }} />)
    expect(screen.getByText('On track')).toBeInTheDocument()
    expect(screen.getByText(/org time/)).toBeInTheDocument()
  })

  it('leaves the organization’s time out when it is the viewer’s own zone', () => {
    const own = Intl.DateTimeFormat().resolvedOptions().timeZone
    render(<ClockChip enteredAt={entered} dueAt={due} status="active" clock={{ now: at(8), orgZone: own }} />)
    expect(screen.getByText('Due soon')).toBeInTheDocument()
    expect(screen.queryByText(/org time/)).toBeNull()
  })

  it('says nothing for no clock unless asked, and No clock when asked', () => {
    const { container, rerender } = render(<ClockChip enteredAt={entered} dueAt={null} status="active" />)
    expect(container).toBeEmptyDOMElement()
    rerender(<ClockChip enteredAt={entered} dueAt={null} status="active" showEmpty />)
    expect(screen.getByText('No clock')).toBeInTheDocument()
  })
})

describe('StageBadge', () => {
  it('shows a stand-in and a vacant seat, and nothing otherwise', () => {
    const { container, rerender } = render(<StageBadge badge={null} />)
    expect(container).toBeEmptyDOMElement()
    rerender(<StageBadge badge="acting for Asha Rao" />)
    expect(screen.getByText('Acting for Asha Rao')).toBeInTheDocument()
    rerender(<StageBadge badge="vacant seat" />)
    expect(screen.getByText('Vacant seat')).toBeInTheDocument()
  })
})
