import { describe, expect, it } from 'vitest'
import { cleanup, fireEvent, screen, within } from '@testing-library/react'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { Sidebar } from './Sidebar'

function renderSidebar(snapshot = makeSnapshot()) {
  renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, snapshot)
  return within(screen.getByRole('navigation'))
}

describe('Sidebar', () => {
  it('shows a short menu of grouped entries for a Personal account', () => {
    const nav = renderSidebar(makeSnapshot('PERSONAL'))
    const labels = nav.getAllByRole('link').map(l => l.textContent)
    expect(labels).toEqual(['Home', 'Chat', 'Inbox', 'Routines', 'Agents', 'Activity'])
    expect(nav.getByRole('link', { name: 'Inbox' })).toHaveAttribute('href', '/notifications')
    expect(nav.queryByRole('link', { name: 'Discover' })).not.toBeInTheDocument()
    expect(nav.getByRole('link', { name: 'Routines' })).toHaveAttribute('href', '/tasks')
    expect(nav.getByRole('link', { name: 'Activity' })).toHaveAttribute('href', '/activity')
  })

  it('keeps configuration pages out of the left menu', () => {
    const nav = renderSidebar(makeSnapshot('PERSONAL'))
    for (const label of ['Connectors', 'Guardrails', 'Usage', 'Devices', 'AI models', 'Security', 'Help', 'Workflows', 'Run history']) {
      expect(nav.queryByRole('link', { name: label })).not.toBeInTheDocument()
    }
  })

  it('keeps Help and Settings at the foot of the left menu, and Sign out in the account menu', () => {
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('PERSONAL'))
    expect(screen.getByRole('link', { name: 'Help' })).toHaveAttribute('href', '/help')
    expect(screen.getByRole('link', { name: 'Settings' })).toHaveAttribute('href', '/settings')
    fireEvent.click(screen.getByRole('button', { name: 'Open account menu' }))
    const menu = within(screen.getByRole('menu', { name: 'Account menu' }))
    expect(menu.queryByRole('menuitem', { name: 'Settings' })).not.toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: 'Find an organization to join' })).toHaveAttribute('href', '/discover')
    expect(menu.getByRole('menuitem', { name: 'Sign out' })).toBeInTheDocument()
    expect(menu.getByRole('radiogroup', { name: 'Theme' })).toBeInTheDocument()
    expect(menu.getByText('me@example.com')).toBeInTheDocument()
  })

  it('switches accounts from the account menu at the top of the left menu', () => {
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('PERSONAL'))
    expect(screen.getAllByRole('button', { expanded: false })).toHaveLength(1) // only the account menu opens a popup
    fireEvent.click(screen.getByRole('button', { name: 'Open account menu' }))
    const menu = within(screen.getByRole('menu', { name: 'Account menu' }))
    expect(menu.getByText('Accounts')).toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: /Acme/ })).toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: 'Create organization' })).toBeInTheDocument()
    expect(menu.getByRole('menuitem', { name: /Invitations/ })).toHaveAttribute('href', '/invitations')
  })

  it('groups an Organization Owner\'s pages under Organization', () => {
    const nav = renderSidebar(makeSnapshot('ORGANIZATION', 'OWNER'))
    const labels = nav.getAllByRole('link').map(l => l.textContent)
    expect(labels).toEqual(['Home', 'Inbox', 'Organization', 'My agents'])
    expect(nav.getByRole('link', { name: 'Organization' })).toHaveAttribute('href', '/members')
  })

  it('leaves Organization out when the role can open none of its pages', () => {
    const nav = renderSidebar(makeSnapshot('ORGANIZATION', 'USER', { permissions: [] }))
    expect(nav.queryByRole('link', { name: 'Organization' })).not.toBeInTheDocument()
  })

  it('shows the active account in the switcher', () => {
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('ORGANIZATION', 'ADMIN'))
    const button = screen.getByRole('button', { name: 'Open account menu' })
    expect(within(button).getByText('Acme')).toBeInTheDocument()
    // A short line that fits the menu; the full description is the tooltip.
    expect(within(button).getByText('Organization · Admin')).toBeInTheDocument()
    expect(button).toHaveAttribute('title', 'Acme · Private organization · Admin')
  })

  it('shows Platform only to the Super Admin', () => {
    expect(renderSidebar(makeSnapshot('PERSONAL')).queryByRole('link', { name: 'Platform' })).not.toBeInTheDocument()
    cleanup()
    const nav = renderSidebar(makeSnapshot('ORGANIZATION', 'USER', { platformRole: 'SUPER_ADMIN' }))
    expect(nav.getByRole('link', { name: 'Platform' })).toHaveAttribute('href', '/admin/listings')
  })

  it('marks public organizations and the Super Admin in the account switcher', () => {
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />,
      makeSnapshot('ORGANIZATION', 'OWNER', { platformRole: 'SUPER_ADMIN', publicWorkspaceIds: ['ws-acme'] }))
    expect(screen.getByText('Public')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Open account menu' })).toHaveAttribute('title', 'Acme · Public organization · Owner')
    fireEvent.click(screen.getByRole('button', { name: 'Open account menu' }))
    expect(screen.getByText('Super Admin')).toBeInTheDocument()
  })

  it('calls an unlisted organization private', () => {
    renderWithSnapshot(<Sidebar collapsed={false} onToggleCollapsed={() => {}} />, makeSnapshot('ORGANIZATION', 'ADMIN'))
    expect(screen.getByRole('button', { name: 'Open account menu' })).toHaveAttribute('title', 'Acme · Private organization · Admin')
    expect(screen.queryByText('Super Admin')).not.toBeInTheDocument()
  })
})

describe('Sidebar sections', () => {
  it('puts an organization\'s own pages under Organization and the person\'s agents under You', () => {
    const nav = renderSidebar(makeSnapshot('ORGANIZATION', 'OWNER'))
    expect(within(nav.getByRole('group', { name: 'Organization' })).getByRole('link', { name: 'Organization' })).toBeInTheDocument()
    expect(within(nav.getByRole('group', { name: 'You' })).getByRole('link', { name: 'My agents' })).toHaveAttribute('href', '/agents')
  })

  it('keeps one plain list for an Individual account', () => {
    const nav = renderSidebar(makeSnapshot('PERSONAL'))
    expect(nav.queryByRole('group', { name: 'You' })).toBeNull()
  })
})
