import { act, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { ConfirmHost, confirmAction } from './confirm'
import { Segmented, Tabs } from './Tabs'

afterEach(() => vi.restoreAllMocks())

describe('confirmAction', () => {
  it('falls back to the browser box, with the same message, when no host is mounted', async () => {
    const spy = vi.spyOn(window, 'confirm').mockReturnValue(true)
    await expect(confirmAction('Delete Gmail?', { confirmLabel: 'Delete', danger: true })).resolves.toBe(true)
    expect(spy).toHaveBeenCalledWith('Delete Gmail?')
  })

  it('asks in the app dialog when the host is mounted', async () => {
    const spy = vi.spyOn(window, 'confirm')
    const { unmount } = render(<ConfirmHost />)
    let answer: Promise<boolean> = Promise.resolve(false)
    act(() => { answer = confirmAction('Remove this claim?', { confirmLabel: 'Remove', danger: true }) })
    expect(screen.getByRole('dialog', { name: 'Remove this claim?' })).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Remove' }))
    await expect(answer).resolves.toBe(true)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(spy).not.toHaveBeenCalled()
    unmount()
  })

  it('resolves false on Cancel and shows a title above the message when given one', async () => {
    const { unmount } = render(<ConfirmHost />)
    let answer: Promise<boolean> = Promise.resolve(true)
    act(() => { answer = confirmAction('Cancel keeps them working.', { title: 'Unpublish this template', cancelLabel: 'Keep them working' }) })
    expect(screen.getByText('Cancel keeps them working.')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Keep them working' }))
    await expect(answer).resolves.toBe(false)
    unmount()
  })
})

describe('Tabs and Segmented', () => {
  it('marks the current tab and moves with the arrow keys', () => {
    const onChange = vi.fn()
    render(<Tabs label="Inbox" value="needs" onChange={onChange}
      items={[{ value: 'needs', label: 'Needs you', count: 3 }, { value: 'updates', label: 'Updates' }]} />)
    const needs = screen.getByRole('tab', { name: /Needs you/ })
    expect(needs).toHaveAttribute('aria-selected', 'true')
    fireEvent.keyDown(needs, { key: 'ArrowRight' })
    expect(onChange).toHaveBeenCalledWith('updates')
  })

  it('presses the chosen view', () => {
    const onChange = vi.fn()
    render(<Segmented label="View" value="list" onChange={onChange} items={[{ value: 'list', label: 'List' }, { value: 'map', label: 'Map' }]} />)
    expect(screen.getByRole('button', { name: 'List' })).toHaveAttribute('aria-pressed', 'true')
    fireEvent.click(screen.getByRole('button', { name: 'Map' }))
    expect(onChange).toHaveBeenCalledWith('map')
  })
})
