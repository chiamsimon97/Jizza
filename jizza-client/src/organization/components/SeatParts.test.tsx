import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { HeadBadge, PersonLine, SeatAvatar, SeatStatus } from './SeatParts'
import { seat } from '@/organization/model/fixtures'
import { seatState } from '@/organization/model/chart'

describe('PersonLine', () => {
  it('shows the email under the name', () => {
    render(<PersonLine name="Ravi Kumar" email="ravi@acme.test" />)
    expect(screen.getByText('Ravi Kumar')).toBeInTheDocument()
    expect(screen.getByText('ravi@acme.test')).toBeInTheDocument()
  })

  it('shows an address once when it is also the name', () => {
    render(<PersonLine name={null} email="ravi@acme.test" />)
    expect(screen.getAllByText('ravi@acme.test')).toHaveLength(1)
  })
})

describe('SeatStatus', () => {
  const show = (s: ReturnType<typeof seat>) => render(<SeatStatus seat={s} state={seatState(s)} />)

  it('says Open role in words', () => {
    show(seat('a', 'u', 'QA'))
    expect(screen.getByText('Open role, nobody yet')).toBeInTheDocument()
  })

  it('says who a seat is planned for and what became of the invitation', () => {
    show(seat('a', 'u', 'QA', { plannedHolderName: 'Kavya', plannedHolderEmail: 'k@acme.test', invited: true }))
    expect(screen.getByText('for Kavya, invitation sent')).toBeInTheDocument()
  })

  it('says an invitation expired', () => {
    show(seat('a', 'u', 'QA', { plannedHolderName: 'Kavya', plannedHolderEmail: 'k@acme.test', invitationExpired: true }))
    expect(screen.getByText('for Kavya, invitation expired')).toBeInTheDocument()
  })

  it('says a planned holder has no account', () => {
    show(seat('a', 'u', 'QA', { plannedHolderName: 'Aarav' }))
    expect(screen.getByText('for Aarav, no account')).toBeInTheDocument()
  })

  it('shows nothing for a filled seat', () => {
    const { container } = render(<SeatStatus seat={seat('a', 'u', 'QA', { holderUserId: 'x' })} state="filled" />)
    expect(container).toBeEmptyDOMElement()
  })
})

describe('SeatAvatar and HeadBadge', () => {
  it('draws initials for a person and hides the circle from screen readers', () => {
    const { container } = render(<SeatAvatar label="Ravi Kumar" />)
    expect(screen.getByText('RK')).toBeInTheDocument()
    expect(container.firstChild).toHaveAttribute('aria-hidden', 'true')
  })

  it('draws a dashed circle for a vacant seat, and labels the head in words', () => {
    const { container } = render(<><SeatAvatar vacant /><HeadBadge /></>)
    expect(container.querySelector('.border-dashed')).not.toBeNull()
    expect(screen.getByText('Head seat')).toBeInTheDocument()
  })
})
