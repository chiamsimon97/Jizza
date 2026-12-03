import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { guardrailsApi } from '@/api/guardrails'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { TopBar } from './TopBar'

vi.mock('@/api/guardrails', () => ({
  guardrailsApi: {
    overview: vi.fn(async () => ({ paused: false })),
    setPaused: vi.fn(async () => ({ message: 'ok' })),
  },
}))

afterEach(() => vi.clearAllMocks())

describe('TopBar', () => {
  it('asks before pausing every agent, then pauses', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
    renderWithSnapshot(<TopBar />, makeSnapshot('PERSONAL'))
    const pause = await screen.findByRole('button', { name: 'Pause all' })
    expect(screen.getByText('Agents running')).toBeInTheDocument()
    fireEvent.click(pause)
    await waitFor(() => expect(confirm).toHaveBeenCalledTimes(1))
    expect(guardrailsApi.setPaused).not.toHaveBeenCalled()
    fireEvent.click(pause)
    await waitFor(() => expect(guardrailsApi.setPaused).toHaveBeenCalledWith(true))
    confirm.mockRestore()
  })

  it('shows the paused state with Resume, which does not ask', async () => {
    vi.mocked(guardrailsApi.overview).mockResolvedValue({ paused: true } as never)
    renderWithSnapshot(<TopBar />, makeSnapshot('PERSONAL'))
    expect(await screen.findByText('All agents are paused.')).toBeInTheDocument()
    fireEvent.click(screen.getAllByRole('button', { name: 'Resume' })[0])
    await waitFor(() => expect(guardrailsApi.setPaused).toHaveBeenCalledWith(false))
  })

  it('has no pause control in an Organization account, whose kill switch is personal', async () => {
    renderWithSnapshot(<TopBar />, makeSnapshot('ORGANIZATION', 'OWNER'))
    expect(screen.getByRole('button', { name: /Ask Jizza/ })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Pause all' })).not.toBeInTheDocument()
    expect(guardrailsApi.overview).not.toHaveBeenCalled()
  })
})
