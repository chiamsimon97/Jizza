import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { authApi } from '@/api/auth'
import { RecoverPage } from './RecoverPage'

vi.mock('@/api/auth', () => ({
  authApi: { requestReset: vi.fn(async () => undefined), completeReset: vi.fn(async () => undefined) },
}))

afterEach(() => vi.clearAllMocks())

function renderAt(path = '/recover') {
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/recover" element={<RecoverPage />} />
        <Route path="/login" element={<p>Sign-in page</p>} />
      </Routes>
    </MemoryRouter>,
  )
}

const type = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })

describe('RecoverPage', () => {
  it('emails a code, then sets the new password with it and goes to sign in', async () => {
    renderAt()
    type('Email', 'meera@example.com')
    fireEvent.click(screen.getByRole('button', { name: 'Email me a code' }))
    expect(await screen.findByLabelText('Code from the email')).toBeInTheDocument()
    expect(authApi.requestReset).toHaveBeenCalledWith('meera@example.com')
    type('Code from the email', ' 123456 ')
    type('New password', 'Correct-Horse-42')
    type('Repeat new password', 'Correct-Horse-42')
    fireEvent.click(screen.getByRole('button', { name: 'Set new password' }))
    await waitFor(() => expect(authApi.completeReset).toHaveBeenCalledWith('123456', 'Correct-Horse-42'))
    expect(await screen.findByText('Sign-in page')).toBeInTheDocument()
  })

  it('stops when the two passwords differ', async () => {
    renderAt('/recover?code=abc')
    type('New password', 'Correct-Horse-42')
    type('Repeat new password', 'Correct-Horse-43')
    fireEvent.click(screen.getByRole('button', { name: 'Set new password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('The new passwords do not match.')
    expect(authApi.completeReset).not.toHaveBeenCalled()
  })

  it('shows the server error when the code is wrong', async () => {
    vi.mocked(authApi.completeReset).mockRejectedValueOnce(new Error('That code has expired. Get a new one.'))
    renderAt('/recover?code=old')
    type('New password', 'Correct-Horse-42')
    type('Repeat new password', 'Correct-Horse-42')
    fireEvent.click(screen.getByRole('button', { name: 'Set new password' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('That code has expired.')
  })
})
