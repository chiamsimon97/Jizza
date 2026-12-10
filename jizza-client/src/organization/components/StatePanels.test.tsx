import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { accessView } from '@/organization/model/fixtures'
import { askAnAdmin, ChartEmpty, NoPermission, NotTurnedOn, ViewingAs } from './StatePanels'

describe('StatePanels', () => {
  it('says Ask an Admin of the account', () => {
    expect(askAnAdmin('Acme Soft')).toBe('Ask an Admin of Acme Soft.')
    render(<NoPermission orgName="Acme Soft" what="change the org chart" />)
    expect(screen.getByText("You can't change the org chart")).toBeInTheDocument()
    expect(screen.getByText(/Ask an Admin of Acme Soft\./)).toBeInTheDocument()
  })

  it('offers Turn Blueprints on only to someone who may', () => {
    const onEnable = vi.fn()
    const { rerender } = render(<NotTurnedOn orgName="Acme Soft" canEnable onEnable={onEnable} enabling={false} />)
    fireEvent.click(screen.getByRole('button', { name: 'Turn Blueprints on' }))
    expect(onEnable).toHaveBeenCalled()
    rerender(<NotTurnedOn orgName="Acme Soft" canEnable={false} onEnable={onEnable} enabling={false} />)
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
    expect(screen.getByText(/Ask an Admin of Acme Soft\./)).toBeInTheDocument()
  })

  it('draws the empty chart with its two starting points', () => {
    const onUnit = vi.fn(); const onSeat = vi.fn()
    render(<ChartEmpty onAddUnit={onUnit} onAddSeat={onSeat} />)
    expect(screen.getByText('Start from a template or add your first team.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Add a team' }))
    fireEvent.click(screen.getByRole('button', { name: 'Add a seat' }))
    expect(onUnit).toHaveBeenCalled(); expect(onSeat).toHaveBeenCalled()
  })

  it('links the empty chart to Templates for someone who may install a pack', () => {
    const { rerender } = render(<MemoryRouter><ChartEmpty templatesHref="/blueprints/templates" onAddUnit={vi.fn()} /></MemoryRouter>)
    expect(screen.getByRole('link', { name: 'Choose a template' })).toHaveAttribute('href', '/blueprints/templates')
    rerender(<MemoryRouter><ChartEmpty onAddUnit={vi.fn()} /></MemoryRouter>)
    expect(screen.queryByRole('link', { name: 'Choose a template' })).not.toBeInTheDocument()
  })

  it('says whose roles the page is drawn for, as a pill', () => {
    const { rerender } = render(<ViewingAs access={accessView()} />)
    expect(screen.getByText('You: CEO')).toHaveAttribute('title', 'Drawn for your roles: CEO in Acme Soft')
    rerender(<ViewingAs access={accessView({ seats: [], role: 'USER' })} />)
    expect(screen.getByText('You: no role yet')).toBeInTheDocument()
    // The Owner needs no role to manage, so the pill says so instead of calling them a member.
    rerender(<ViewingAs access={accessView({ seats: [] })} />)
    expect(screen.getByText('You: Owner, sees everything')).toBeInTheDocument()
    rerender(<ViewingAs access={accessView({ seats: [], role: 'ADMIN' })} />)
    expect(screen.getByText('You: Admin, no role yet')).toBeInTheDocument()
    rerender(<ViewingAs access={accessView()} viewOnly orgName="Acme" />)
    expect(screen.getByText('View only')).toHaveAttribute('title', 'You can look but not change. Ask an Admin of Acme.')
    rerender(<ViewingAs access={undefined} />)
    expect(screen.queryByText(/You:/)).not.toBeInTheDocument()
  })
})
