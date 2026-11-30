import { beforeEach, describe, expect, it } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { SeatNotice, seatNoticeText } from './SeatNotice'

beforeEach(() => localStorage.clear())

describe('SeatNotice', () => {
  it('says the account keeps the name on the work, also after they leave', () => {
    render(<SeatNotice orgName="Acme Soft" />)
    expect(screen.getByRole('note')).toHaveTextContent('Acme Soft will keep your name on the work you do here, also after you leave.')
    expect(seatNoticeText('Acme Soft')).toBe('Acme Soft will keep your name on the work you do here, also after you leave.')
  })

  it('tells the person seating someone what the other person will see', () => {
    render(<SeatNotice orgName="Acme Soft" forOther />)
    expect(screen.getByRole('note')).toHaveTextContent('They will see this: “Acme Soft will keep your name')
  })

  it('can be put away and stays away', () => {
    const first = render(<SeatNotice orgName="Acme Soft" dismissKey="k" />)
    fireEvent.click(screen.getByRole('button', { name: 'Dismiss this notice' }))
    expect(screen.queryByRole('note')).not.toBeInTheDocument()
    first.unmount()
    render(<SeatNotice orgName="Acme Soft" dismissKey="k" />)
    expect(screen.queryByRole('note')).not.toBeInTheDocument()
  })
})
