import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen } from '@testing-library/react'
import { Route, Routes } from 'react-router-dom'
import { renderWithSnapshot } from '@/test/utils'
import { AnswerLinkPage } from './AnswerLinkPage'
import { answerLinksApi, type AnswerLinkView } from '@/api/notifications'

const waiting: AnswerLinkView = { id: 'n1', from: 'Kai', kind: 'PERMISSION_REQUEST', state: 'waiting', expiresAt: null, reasonRequired: false, canDecline: true }
const page = () => renderWithSnapshot(<Routes><Route path="/answer/:id" element={<AnswerLinkPage />} /></Routes>, undefined, '/answer/n1?t=secret')

afterEach(() => vi.restoreAllMocks())

describe('Answer link from a reminder email', () => {
  it('shows who is waiting, sends approving into Jizza, and declines from the page', async () => {
    const view = vi.spyOn(answerLinksApi, 'view').mockResolvedValue(waiting)
    const decline = vi.spyOn(answerLinksApi, 'decline').mockResolvedValue({ ...waiting, state: 'answered' })
    page()

    expect(await screen.findByRole('heading', { name: 'Kai is waiting for your OK' })).toBeInTheDocument()
    expect(view).toHaveBeenCalledWith('n1', 'secret')
    expect(screen.getByRole('link', { name: /Open in Jizza to approve/ })).toHaveAttribute('href', '/notifications?focus=n1')

    fireEvent.click(screen.getByRole('button', { name: 'Decline' }))
    fireEvent.change(screen.getByLabelText(/Why not/), { target: { value: 'Not now' } })
    fireEvent.click(screen.getByRole('button', { name: 'Decline' }))
    expect(await screen.findByText(/Declined. Kai won’t go ahead./)).toBeInTheDocument()
    expect(decline).toHaveBeenCalledWith('n1', 'secret', 'Not now')
  })

  it('offers no decline for a question that needs a written answer', async () => {
    vi.spyOn(answerLinksApi, 'view').mockResolvedValue({ ...waiting, kind: 'INSTRUCTION_REQUIRED', canDecline: false })
    page()
    expect(await screen.findByRole('heading', { name: 'Kai needs an answer from you' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Decline' })).not.toBeInTheDocument()
  })
})
