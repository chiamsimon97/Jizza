import { describe, expect, it } from 'vitest'
import { fireEvent, render, screen, within } from '@testing-library/react'
import { InSection, PanelSection, PanelSlots, usePanelSlots } from './PanelSection'
import { SECTION_ORDER } from './sections'

function Panel({ attention }: { attention?: boolean }) {
  const { slots, elements, filled } = usePanelSlots()
  return (
    <PanelSlots slots={slots}>
      {SECTION_ORDER.map(id => <PanelSection key={id} id={id} element={elements[id]} shown={filled(id)}
        summary={id === 'timing' ? '3 tries, 1 s apart' : undefined} attention={id === 'timing' ? attention : undefined} />)}
      {/* Written in any order, shown in the panel's. */}
      <InSection id="timing"><input aria-label="Tries" defaultValue="3" /></InSection>
      <InSection id="do"><input aria-label="Address" /></InSection>
    </PanelSlots>
  )
}

describe('PanelSection', () => {
  it('shows only the sections with something in them, in the panel order', () => {
    render(<Panel />)
    const shown = screen.getAllByRole('region').filter(r => !r.classList.contains('hidden')).map(r => r.getAttribute('aria-label'))
    expect(shown).toEqual(['What to do', 'Timing & reliability'])
    expect(within(screen.getByRole('region', { name: 'What to do' })).getByRole('textbox', { name: 'Address' })).toBeInTheDocument()
  })

  it('folds rarely changed sections with a summary, and keeps their fields mounted', () => {
    render(<Panel />)
    const toggle = screen.getByRole('button', { name: /^Timing & reliability/ })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')
    expect(toggle).toHaveTextContent('3 tries, 1 s apart')
    const tries = screen.getByRole('textbox', { name: 'Tries' }) as HTMLInputElement
    fireEvent.change(tries, { target: { value: '5' } })
    fireEvent.click(toggle)
    fireEvent.click(toggle)
    expect((screen.getByRole('textbox', { name: 'Tries' }) as HTMLInputElement).value).toBe('5')
  })

  it('opens a folded section that needs attention', () => {
    render(<Panel attention />)
    expect(screen.getByRole('button', { name: /^Timing & reliability/ })).toHaveAttribute('aria-expanded', 'true')
  })
})
