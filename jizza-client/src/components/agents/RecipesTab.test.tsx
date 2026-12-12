import { describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import type { Recipe } from '@/api/recipes'
import type { AgentDto } from '@/types'

const restore = vi.fn((_id: string, _v: number) => Promise.resolve({}))
const update = vi.fn((_id: string, _d: unknown) => Promise.resolve({}))
const brief: Recipe = {
  id: 'r1', agentId: 'a1', name: 'Meeting brief', whenToUse: 'When I ask about a meeting',
  steps: '1. Find the meeting\n2. Look up the people', apps: ['Calendar'], enabled: true, uses: 4,
  updatedAt: '2026-12-12T03:00:00Z', version: 2, source: 'org', locked: false, unused: true,
  templateId: 't1', templateVersion: 1, templateLatest: 2,
}

vi.mock('@/api/recipes', async (orig) => ({
  ...(await orig<typeof import('@/api/recipes')>()),
  recipesApi: {
    list: () => Promise.resolve([brief]),
    versions: () => Promise.resolve([
      { version: 2, name: brief.name, whenToUse: brief.whenToUse, steps: brief.steps, apps: [], source: 'person', reason: null, at: '2026-12-12T03:00:00Z' },
      { version: 1, name: brief.name, whenToUse: brief.whenToUse, steps: '1. Find the meeting', apps: [], source: 'org', reason: 'Added from your organization', at: '2026-12-11T03:00:00Z' },
    ]),
    restore: (id: string, v: number) => restore(id, v),
    update: (id: string, d: unknown) => update(id, d),
    create: vi.fn(), remove: vi.fn(),
  },
}))

const takeUpdate = vi.fn((_id: string) => Promise.resolve({}))
vi.mock('@/api/recipeTemplates', () => ({
  recipeTemplatesApi: {
    available: () => Promise.resolve([{ id: 't1', workspaceId: 'w1', workspaceName: 'Acme Soft', name: 'Client update',
      whenToUse: 'When I ask for a client update', steps: '1. Open the Jobs', apps: [], version: 2, published: true, addedTo: [] }]),
    add: vi.fn(() => Promise.resolve({})),
    takeUpdate: (id: string) => takeUpdate(id),
  },
}))

import { RecipesTab } from './RecipesTab'

describe('RecipesTab', () => {
  it('shows where a recipe came from, that it is unused, and restores an older version', async () => {
    renderWithSnapshot(<RecipesTab agent={{ id: 'a1', name: 'Jizza' } as AgentDto} />, makeSnapshot())
    expect((await screen.findAllByText('From your organization')).length).toBeGreaterThan(0)
    expect(screen.getByText('Newer version from your organization')).toBeInTheDocument()
    expect(screen.getByText('Not used for 60 days')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /Take version 2/ }))
    await waitFor(() => expect(takeUpdate).toHaveBeenCalledWith('r1'))
    fireEvent.click(await screen.findByRole('button', { name: /From your organization/ }))
    expect(await screen.findByText('Client update')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Add to Jizza' })).toBeInTheDocument()
    fireEvent.click(screen.getByLabelText('Lock Meeting brief'))
    await waitFor(() => expect(update).toHaveBeenCalledWith('r1', { locked: true }))
    fireEvent.click(screen.getByLabelText('Versions of Meeting brief'))
    expect(await screen.findByText('Added from your organization')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Restore' }))
    await waitFor(() => expect(restore).toHaveBeenCalledWith('r1', 1))
  })
})
