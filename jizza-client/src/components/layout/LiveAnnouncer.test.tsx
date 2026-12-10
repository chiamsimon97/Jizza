import { afterEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import { renderWithSnapshot, makeSnapshot } from '@/test/utils'
import { notificationsApi } from '@/api/notifications'
import { LiveAnnouncer } from './LiveAnnouncer'

afterEach(() => vi.restoreAllMocks())

describe('LiveAnnouncer', () => {
  it('announces nothing at first, then each new item waiting', async () => {
    const summary = vi.spyOn(notificationsApi, 'summary')
      .mockResolvedValueOnce({ needsYou: 2, urgent: 0, unread: 2 })
      .mockResolvedValue({ needsYou: 3, urgent: 1, unread: 3 })
    const { client } = renderWithSnapshot(<LiveAnnouncer />, makeSnapshot('PERSONAL'))
    await waitFor(() => expect(client.getQueryData(['notifications', 'summary'])).toBeDefined())
    expect(summary).toHaveBeenCalledTimes(1)
    expect(screen.getByRole('status')).toBeEmptyDOMElement()
    await client.refetchQueries({ queryKey: ['notifications', 'summary'] })
    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('1 new item is waiting for you, 1 urgent.'))
  })
})
