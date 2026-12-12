import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { renderWithSnapshot } from '@/test/utils'
import { RegisterPage } from './RegisterPage'
import { authApi } from '@/api/auth'

afterEach(() => { vi.restoreAllMocks(); window.history.replaceState(null, '', '/') })

describe('Sign-up from an invitation link', () => {
  it('reads the token from after the #, looks it up by POST and clears it from the address bar', async () => {
    window.history.replaceState(null, '', '/register#invite=tok123')
    const lookup = vi.spyOn(authApi, 'invitation').mockResolvedValue({ email: 'bob@acme.test', workspaceName: 'Acme' })
    renderWithSnapshot(<Routes><Route path="/register" element={<RegisterPage />} /></Routes>, undefined, '/register')
    expect(await screen.findByText(/You were invited to Acme/)).toBeInTheDocument()
    expect(lookup).toHaveBeenCalledWith('tok123')
    expect(window.location.hash).toBe('')
  })

  it('still accepts a link sent before the change (?invite=)', async () => {
    const lookup = vi.spyOn(authApi, 'invitation').mockResolvedValue({ email: 'bob@acme.test', workspaceName: 'Acme' })
    renderWithSnapshot(<Routes><Route path="/register" element={<RegisterPage />} /></Routes>, undefined, '/register?invite=old1')
    expect(await screen.findByText(/You were invited to Acme/)).toBeInTheDocument()
    expect(lookup).toHaveBeenCalledWith('old1')
  })
})
