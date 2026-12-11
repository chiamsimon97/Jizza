import { useState } from 'react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import { Link, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom'
import { organizationApi } from '@/api/organization'
import { Dialog } from '@/components/ui/Dialog'
import { isSettingsPath } from '@/components/layout/navigation'
import { makeSnapshot, renderWithSnapshot } from '@/test/utils'
import { SettingsLayout } from './SettingsLayout'
import { SettingsDialogProvider, useSettingsBackdrop, useSettingsDialog } from './settingsDialog'

/** A page with state of its own, to show the page behind Settings is not lost. */
function ChatPage() {
  const [count, setCount] = useState(0)
  const where = useLocation()
  return (
    <div>
      <p>chat page at {where.pathname}</p>
      <button onClick={() => setCount(c => c + 1)}>Typed {count}</button>
      <Link to="/settings">Open settings</Link>
      <Link to="/connectors">Open connectors</Link>
    </div>
  )
}

function GeneralSection() {
  const [inner, setInner] = useState(false)
  return (
    <div>
      <p>general section</p>
      <input aria-label="Name" />
      <button onClick={() => setInner(true)}>Open inner</button>
      <Dialog open={inner} onClose={() => setInner(false)} title="Inner"><button>Inner button</button></Dialog>
    </div>
  )
}

function Overlay() {
  const { location } = useSettingsDialog()
  if (!isSettingsPath(location.pathname)) return null
  return (
    <Routes location={location}>
      <Route element={<SettingsLayout />}>
        <Route path="/settings/general" element={<GeneralSection />} />
        <Route path="/settings/security" element={<p>security section</p>} />
        <Route path="/connectors" element={<p>connectors section</p>} />
      </Route>
      <Route path="/settings" element={<Navigate to="/settings/general" replace />} />
    </Routes>
  )
}

/** The same wiring as App: the routes render at the page behind, the dialog at the real address. */
function Harness() {
  const { routesLocation, state } = useSettingsBackdrop()
  return (
    <SettingsDialogProvider value={state}>
      <Routes location={routesLocation}>
        <Route element={<><Outlet /><Overlay /></>}>
          <Route path="/chat" element={<ChatPage />} />
          <Route path="/members" element={<p>members page</p>} />
          <Route path="/home" element={<p>home page</p>} />
          <Route path="/settings/*" element={null} />
          <Route path="/connectors" element={null} />
        </Route>
      </Routes>
    </SettingsDialogProvider>
  )
}

afterEach(() => vi.restoreAllMocks())

function settingsDialog() {
  return screen.getByRole('dialog', { name: 'Settings' })
}

describe('Settings dialog', () => {
  it('opens over the page the person was on, which keeps its state', async () => {
    vi.spyOn(organizationApi, 'status').mockResolvedValue({ server: false, organization: false })
    renderWithSnapshot(<Harness />, makeSnapshot('PERSONAL'), '/chat')
    fireEvent.click(screen.getByRole('button', { name: 'Typed 0' }))
    fireEvent.click(screen.getByRole('link', { name: 'Open settings' }))

    const dialog = within(await screen.findByRole('dialog', { name: 'Settings' }))
    expect(settingsDialog()).toHaveAttribute('aria-modal', 'true')
    expect(dialog.getByText('general section')).toBeInTheDocument()
    const nav = within(dialog.getByRole('navigation', { name: 'Settings' }))
    expect(nav.getAllByRole('link').map(l => l.textContent))
      .toEqual(['General', 'Security', 'AI models', 'Devices', 'Channels', 'Apps', 'Ways into apps', 'Permissions'])
    // The page behind is still there, at its own address, with what was typed.
    expect(screen.getByText('chat page at /chat')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Typed 1', hidden: true })).toBeInTheDocument()

    fireEvent.click(nav.getByRole('link', { name: 'Security' }))
    expect(await dialog.findByText('security section')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Typed 1', hidden: true })).toBeInTheDocument()

    fireEvent.click(dialog.getByRole('button', { name: 'Close settings' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Settings' })).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'Typed 1' })).toBeInTheDocument()
  })

  it('opens on the section a link points at, such as Connectors', async () => {
    renderWithSnapshot(<Harness />, makeSnapshot('PERSONAL'), '/chat')
    fireEvent.click(screen.getByRole('link', { name: 'Open connectors' }))
    const dialog = within(await screen.findByRole('dialog', { name: 'Settings' }))
    expect(dialog.getByText('connectors section')).toBeInTheDocument()
    expect(dialog.getByRole('link', { name: 'Apps' })).toHaveAttribute('aria-current', 'page')
  })

  it('closes with Esc', async () => {
    renderWithSnapshot(<Harness />, makeSnapshot('PERSONAL'), '/chat')
    fireEvent.click(screen.getByRole('link', { name: 'Open settings' }))
    await screen.findByRole('dialog', { name: 'Settings' })
    fireEvent.keyDown(document.activeElement ?? document.body, { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Settings' })).not.toBeInTheDocument())
    expect(screen.getByText('chat page at /chat')).toBeInTheDocument()
  })

  it('leaves Esc to a dialog opened from a section', async () => {
    renderWithSnapshot(<Harness />, makeSnapshot('PERSONAL'), '/settings/general')
    fireEvent.click(await screen.findByRole('button', { name: 'Open inner' }))
    expect(screen.getByRole('dialog', { name: 'Inner' })).toBeInTheDocument()
    fireEvent.keyDown(window, { key: 'Escape' })
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Inner' })).not.toBeInTheDocument())
    expect(screen.getByRole('dialog', { name: 'Settings' })).toBeInTheDocument()
  })

  it('keeps focus inside: it starts on the dialog and Tab wraps around', async () => {
    renderWithSnapshot(<Harness />, makeSnapshot('PERSONAL'), '/chat')
    fireEvent.click(screen.getByRole('link', { name: 'Open settings' }))
    const dialog = await screen.findByRole('dialog', { name: 'Settings' })
    expect(document.activeElement).toBe(dialog)
    const close = within(dialog).getByRole('button', { name: 'Close settings' })
    close.focus()
    fireEvent.keyDown(close, { key: 'Tab' })
    expect(document.activeElement).toBe(within(dialog).getByRole('link', { name: 'General' }))
    fireEvent.keyDown(document.activeElement!, { key: 'Tab', shiftKey: true })
    expect(document.activeElement).toBe(close)
    // Focus that lands on the page behind is brought back.
    screen.getByRole('button', { name: /Typed/, hidden: true }).focus()
    expect(dialog.contains(document.activeElement)).toBe(true)
  })

  it('opened by its address, shows the account\'s home behind it', async () => {
    renderWithSnapshot(<Harness />, makeSnapshot('ORGANIZATION', 'OWNER'), '/settings/security')
    expect(await screen.findByText('security section')).toBeInTheDocument()
    expect(await screen.findByText('home page')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Close settings' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Settings' })).not.toBeInTheDocument())
    expect(screen.getByText('home page')).toBeInTheDocument()
  })

  it('knows which addresses are Settings sections', () => {
    // An app's own editor opens inside Settings too (web redesign phase 8).
    for (const p of ['/settings', '/settings/general', '/settings/devices', '/connectors', '/connectors/gmail', '/connectors/mcp/x', '/guardrails', '/organization/guardrails']) {
      expect(isSettingsPath(p)).toBe(true)
    }
    for (const p of ['/chat', '/connectorsx', '/members', '/settingsx']) {
      expect(isSettingsPath(p)).toBe(false)
    }
  })
})
