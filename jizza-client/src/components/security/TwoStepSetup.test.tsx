import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { TwoStepSetup } from './TwoStepSetup'
import { authApi } from '@/api/auth'

afterEach(() => vi.restoreAllMocks())

describe('Replacing the authenticator', () => {
  it('asks for a code from the current one and sends it', async () => {
    const setup = vi.spyOn(authApi, 'setupMfa').mockResolvedValue({ secret: 'ABCD', provisioningUri: 'otpauth://x' })
    render(<TwoStepSetup replacing onFinished={vi.fn()} />)
    const start = screen.getByRole('button', { name: 'Set up authenticator' })
    expect(start).toBeDisabled()
    fireEvent.change(screen.getByLabelText(/current authenticator app/), { target: { value: '123456' } })
    fireEvent.click(start)
    await waitFor(() => expect(setup).toHaveBeenCalledWith('123456'))
  })

  it('needs no extra code for a first authenticator', async () => {
    const setup = vi.spyOn(authApi, 'setupMfa').mockResolvedValue({ secret: 'ABCD', provisioningUri: 'otpauth://x' })
    render(<TwoStepSetup onFinished={vi.fn()} />)
    expect(screen.queryByLabelText(/current authenticator app/)).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Set up authenticator' }))
    await waitFor(() => expect(setup).toHaveBeenCalledWith(undefined))
  })
})
