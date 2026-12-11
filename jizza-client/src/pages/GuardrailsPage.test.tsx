import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { GuardrailsPage } from './GuardrailsPage'
import { guardrailsApi } from '@/api/guardrails'
import type { ActionType, AutonomyRuleDto, GuardrailCell, GuardrailsOverview } from '@/types'

const TYPES: ActionType[] = ['READ', 'DRAFT', 'CREATE', 'UPDATE', 'DELETE', 'SEND', 'MONEY']

function overview(rules: AutonomyRuleDto[]): GuardrailsOverview {
  const modes = Object.fromEntries(TYPES.map(t => [t, { rule: t === 'SEND' ? 'JIZZA' : 'ASK', locked: false } as GuardrailCell])) as Record<ActionType, GuardrailCell>
  return {
    rules, defaultRule: 'Agents ask before anything that changes the world.', paused: false,
    agents: [{ id: 'kai', key: 'finance', name: 'Kai', orchestrator: false, enabled: true, modes }],
  }
}

afterEach(() => vi.restoreAllMocks())

describe('Permissions: let Jizza decide', () => {
  it('asks the person to tick a box before Jizza may approve messages, and saves the tick on the rule', async () => {
    vi.spyOn(guardrailsApi, 'overview').mockResolvedValue(overview([
      { id: 'r1', agentId: 'kai', toolRef: '*:send', rule: 'JIZZA', limits: null, precedence: 10 },
    ]))
    vi.spyOn(guardrailsApi, 'numbers').mockRejectedValue(new Error('no numbers'))
    const save = vi.spyOn(guardrailsApi, 'saveRule').mockResolvedValue({ rule: 'JIZZA', precedence: 10 })
    renderWithSnapshot(<GuardrailsPage />, makeSnapshot())

    const box = await screen.findByRole('checkbox', { name: 'Let Jizza approve these without asking me' })
    expect(box).not.toBeChecked()
    expect(screen.getByText(/Until you tick this, you are asked/)).toBeInTheDocument()

    fireEvent.click(box)
    await waitFor(() => expect(save).toHaveBeenCalledWith(expect.objectContaining({
      id: 'r1', toolRef: '*:send', rule: 'JIZZA', limits: { jizzaMayApprove: true },
    })))
  })
})
