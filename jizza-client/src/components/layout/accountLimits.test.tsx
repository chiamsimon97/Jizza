import { describe, expect, it } from 'vitest'
import { fireEvent, screen, within } from '@testing-library/react'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { canCreateAccount } from '@/lib/account'
import { GeneralSettingsPage } from '@/pages/settings/GeneralSettingsPage'
import type { WorkspaceSummary } from '@/types'
import { Sidebar } from './Sidebar'

const PERSONAL: WorkspaceSummary = { id: 'ws-personal', type: 'PERSONAL', name: 'Personal', role: 'OWNER' }
const TASKER: WorkspaceSummary = { id: 'ws-tasker', type: 'ORGANIZATION', name: 'Tasker', role: 'OWNER' }

function openMenu(snapshot = makeSnapshot('PERSONAL')) {
  renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, snapshot)
  fireEvent.click(screen.getByRole('button', { name: 'Open account menu' }))
  return within(screen.getByRole('menu', { name: 'Account menu' }))
}

describe('One Organization and one Family per person', () => {
  it('offers Create organization to someone who only belongs to other people\'s organizations', () => {
    const menu = openMenu(makeSnapshot('PERSONAL')) // a User of Acme, owner of nothing
    expect(menu.getByRole('menuitem', { name: 'Create organization' })).toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: 'Create a Family' })).toBeInTheDocument()
  })

  it('hides Create organization once the person owns one', () => {
    const menu = openMenu(makeSnapshot('PERSONAL', 'OWNER', { workspaces: [PERSONAL, TASKER] }))
    expect(menu.queryByRole('menuitem', { name: 'Create organization' })).not.toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: 'Create a Family' })).toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: /Tasker/ })).toBeInTheDocument()
  })

  it('follows the server when it says no more can be created', () => {
    const menu = openMenu(makeSnapshot('PERSONAL', 'OWNER', { canCreateOrganization: false, canCreateFamily: false }))
    expect(menu.queryByRole('menuitem', { name: 'Create organization' })).not.toBeInTheDocument()
    expect(menu.queryByRole('menuitem', { name: 'Create a Family' })).not.toBeInTheDocument()
  })

  it('keeps every organization of someone who owned several before the rule, with no way to add another', () => {
    const second: WorkspaceSummary = { id: 'ws-tasker-org', type: 'ORGANIZATION', name: 'Tasker Org', role: 'OWNER' }
    const menu = openMenu(makeSnapshot('PERSONAL', 'OWNER', { workspaces: [PERSONAL, TASKER, second] }))
    expect(menu.getAllByRole('menuitem', { name: /^Tasker/ }).map(i => i.textContent))
      .toEqual([expect.stringContaining('Tasker'), expect.stringContaining('Tasker Org')])
    expect(menu.queryByRole('menuitem', { name: 'Create organization' })).not.toBeInTheDocument()
  })

  it('applies the same rule on Settings › General', () => {
    renderWithSnapshot(<GeneralSettingsPage />,
      makeSnapshot('PERSONAL', 'OWNER', { workspaces: [PERSONAL, TASKER], canCreateFamily: false }))
    expect(screen.queryByRole('button', { name: 'Create organization' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Create a Family' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Tasker/ })).toBeInTheDocument()
  })

  it('reads the account list when an older server sends no flags', () => {
    const old = { ...makeSnapshot('PERSONAL', 'OWNER', { workspaces: [PERSONAL, TASKER] }) }
    delete old.canCreateOrganization
    delete old.canCreateFamily
    expect(canCreateAccount(old, 'organization')).toBe(false)
    expect(canCreateAccount(old, 'family')).toBe(true)
    expect(canCreateAccount(undefined, 'organization')).toBe(false)
  })
})
