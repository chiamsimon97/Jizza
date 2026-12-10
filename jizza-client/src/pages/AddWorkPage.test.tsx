import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { AddWorkPage, addWorkMessage } from './AddWorkPage'
import { appReachApi } from '@/api/appReach'
import { useAssistantStore } from '@/jizza/assistantStore'

afterEach(() => vi.restoreAllMocks())

describe('Add a kind of work', () => {
  it('writes one plain message with the work, its apps and how often', () => {
    expect(addWorkMessage(' Send the sales report ', ['Zoho CRM', 'Gmail'], 'Every week'))
      .toBe('Add this work to my agents: Send the sales report\nApps it uses: Zoho CRM, Gmail.\nHow often: every week.')
    expect(addWorkMessage('Book tickets', [], 'Not sure')).toBe('Add this work to my agents: Book tickets')
  })

  it('sends it to Jizza in a new chat, with the apps picked and typed', async () => {
    vi.spyOn(appReachApi, 'list').mockResolvedValue({
      apps: [{ key: 'zoho.com', name: 'Zoho CRM', ways: [], order: ['MCP'], chosen: 'MCP', pin: null }],
      rpaAgents: [],
    })
    const send = vi.fn().mockResolvedValue(undefined)
    const newConversation = vi.fn()
    const setDockOpen = vi.fn()
    const before = useAssistantStore.getState()
    useAssistantStore.setState({ send, newConversation, setDockOpen })
    renderWithSnapshot(<AddWorkPage />, makeSnapshot())

    const submit = screen.getByRole('button', { name: 'Plan it with Jizza' })
    expect(submit).toBeDisabled()
    fireEvent.change(screen.getByLabelText('What is the work?'), { target: { value: 'Add website leads to the CRM' } })
    fireEvent.click(await screen.findByRole('button', { name: /^Zoho CRM \(via/ }))
    fireEvent.change(screen.getByLabelText('Other apps'), { target: { value: 'Tally, ' } })
    fireEvent.change(screen.getByLabelText('How often'), { target: { value: 'Every day' } })
    fireEvent.click(submit)

    await waitFor(() => expect(send).toHaveBeenCalledWith(
      'Add this work to my agents: Add website leads to the CRM\nApps it uses: Zoho CRM, Tally.\nHow often: every day.'))
    expect(newConversation).toHaveBeenCalled()
    expect(setDockOpen).toHaveBeenCalledWith(true)
    expect(screen.getByText(/planning it in the chat panel/)).toBeInTheDocument()
    useAssistantStore.setState(before)
  })
})
