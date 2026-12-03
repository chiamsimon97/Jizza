import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, within } from '@testing-library/react'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { GetReadyCard, GetReadyPage } from './GetReady'

vi.mock('@/api/aiModels', () => ({ aiModelsApi: { overview: vi.fn(async () => ({ kinds: [], connected: [], models: [{ ref: 'm', label: 'Claude', ownKey: false }] })) } }))
vi.mock('@/api/auth', () => ({ authApi: { me: vi.fn(async () => ({ mfaEnabled: false })) } }))
vi.mock('@/api/connectorHub', () => ({ connectorHubApi: { list: vi.fn(async () => []) } }))

afterEach(() => { try { localStorage.clear() } catch { /* ignore */ } })

describe('Get Jizza ready', () => {
  it('marks what is set up and links each open step to its page', async () => {
    renderWithSnapshot(<GetReadyPage />, makeSnapshot('PERSONAL'))
    const model = (await screen.findByText('Choose how Jizza thinks')).closest('li')!
    expect(await within(model).findByText('Done')).toBeInTheDocument()
    const twoStep = screen.getByText('Protect your account').closest('li')!
    expect(within(twoStep).getByRole('link', { name: 'Turn on two-step sign-in' })).toHaveAttribute('href', '/settings/security')
    expect(screen.getByRole('link', { name: 'Connect an app' })).toHaveAttribute('href', '/connectors')
  })

  it('shows the chat tip until it is hidden', () => {
    renderWithSnapshot(<GetReadyCard />, makeSnapshot('PERSONAL'))
    expect(screen.getByRole('link', { name: 'Get Jizza ready' })).toHaveAttribute('href', '/welcome')
    fireEvent.click(screen.getByRole('button', { name: 'Hide the getting-started tip' }))
    expect(screen.queryByRole('link', { name: 'Get Jizza ready' })).not.toBeInTheDocument()
  })
})
