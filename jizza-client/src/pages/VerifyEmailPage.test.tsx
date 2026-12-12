import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { renderWithSnapshot } from '@/test/utils'
import { VerifyEmailPage } from './VerifyEmailPage'
import { authApi } from '@/api/auth'

const page = () => renderWithSnapshot(<Routes><Route path="/verify-email" element={<VerifyEmailPage />} /></Routes>, undefined, '/verify-email')

afterEach(() => { vi.restoreAllMocks(); window.history.replaceState(null, '', '/') })

describe('Confirm your email link', () => {
  it('posts the token from after the # and then clears it from the address bar', async () => {
    window.history.replaceState(null, '', '/verify-email#tok123')
    const verify = vi.spyOn(authApi, 'verifyEmail').mockResolvedValue({ message: 'Email confirmed.' })
    page()
    expect(await screen.findByText(/Your email is confirmed/)).toBeInTheDocument()
    expect(verify).toHaveBeenCalledWith('tok123')
    expect(window.location.hash).toBe('')
  })

  it('says so when the link no longer works', async () => {
    window.history.replaceState(null, '', '/verify-email#old')
    vi.spyOn(authApi, 'verifyEmail').mockRejectedValue(new Error('That confirmation link is no longer valid.'))
    page()
    expect(await screen.findByRole('alert')).toHaveTextContent('no longer valid')
  })
})
