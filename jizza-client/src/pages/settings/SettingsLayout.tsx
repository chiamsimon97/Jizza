import { useEffect, useRef } from 'react'
import { createPortal } from 'react-dom'
import { NavLink, Outlet } from 'react-router-dom'
import { Settings, X } from 'lucide-react'
import { accountHome, useAuthorization } from '@/auth/useAuthorization'
import { pathMatches, settingsFor } from '@/components/layout/navigation'
import { useBlueprintsEnabled } from '@/organization/useBlueprintsEnabled'
import { useSettingsDialog } from './settingsDialog'

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'

/** Whether this dialog is the topmost one, so a dialog opened from inside it handles its own keys. */
function isTopmost(el: HTMLElement | null): boolean {
  if (!el) return false
  const dialogs = document.querySelectorAll('[role="dialog"], [role="alertdialog"]')
  return dialogs[dialogs.length - 1] === el
}

/**
 * Settings: the configuration pages (theme, accounts, security, AI models, devices, connectors and
 * guardrails) in a large dialog over the page the person was on, opened from Settings at the foot of
 * the left menu. An app's own editor (a service or an MCP server) opens inside it too. The section list sits on the left on a wide screen and scrolls across the
 * top on a phone. Each section keeps its own address, so a link to one opens the dialog on it.
 * Esc or the close button goes back to the page behind; focus stays inside while it is open.
 */
export function SettingsLayout() {
  const { data: snapshot } = useAuthorization()
  const { location, close, setFallback, hasPageBehind } = useSettingsDialog()
  const { serverOn } = useBlueprintsEnabled()
  const groups = settingsFor(snapshot, { blueprints: serverOn })
  const dialogRef = useRef<HTMLElement>(null)
  const closeRef = useRef(close)
  closeRef.current = close

  // Opened by its address: show the account's home behind it once the account is known.
  useEffect(() => {
    if (!hasPageBehind && snapshot) setFallback(accountHome(snapshot))
  }, [hasPageBehind, snapshot, setFallback])

  // Focus moves in on open and back to what had it on close; the page behind can't scroll.
  useEffect(() => {
    const opener = document.activeElement instanceof HTMLElement ? document.activeElement : null
    dialogRef.current?.focus()
    const overflow = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.body.style.overflow = overflow
      if (opener?.isConnected) opener.focus()
    }
  }, [])

  // Esc closes and Tab stays inside, unless a dialog opened from a section is on top.
  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      const el = dialogRef.current
      if (!el || !isTopmost(el)) return
      if (e.key === 'Escape') {
        e.preventDefault()
        closeRef.current()
        return
      }
      if (e.key !== 'Tab') return
      const items = Array.from(el.querySelectorAll<HTMLElement>(FOCUSABLE))
      if (items.length === 0) { e.preventDefault(); el.focus(); return }
      const first = items[0]
      const last = items[items.length - 1]
      const current = document.activeElement
      if (e.shiftKey && (current === first || current === el || !el.contains(current))) {
        e.preventDefault(); last.focus()
      } else if (!e.shiftKey && (current === last || !el.contains(current))) {
        e.preventDefault(); first.focus()
      }
    }
    function onFocusIn(e: FocusEvent) {
      const el = dialogRef.current
      if (el && isTopmost(el) && e.target instanceof Node && !el.contains(e.target)) el.focus()
    }
    document.addEventListener('keydown', onKey)
    document.addEventListener('focusin', onFocusIn)
    return () => {
      document.removeEventListener('keydown', onKey)
      document.removeEventListener('focusin', onFocusIn)
    }
  }, [])

  return createPortal(
    <div className="fixed inset-0 z-40 flex items-stretch justify-center sm:items-center sm:p-6">
      <div className="absolute inset-0 bg-gray-950/50 backdrop-blur-[2px] animate-fade-in" onClick={close} aria-hidden />
      <section ref={dialogRef} role="dialog" aria-modal="true" aria-labelledby="settings-dialog-title" tabIndex={-1}
        className="relative flex h-full w-full flex-col overflow-hidden bg-white shadow-2xl outline-none dark:bg-gray-900 sm:h-[min(860px,90vh)] sm:max-w-6xl sm:rounded-2xl md:flex-row">
        <aside className="shrink-0 border-b border-gray-100 px-4 pt-4 dark:border-gray-800 md:w-60 md:overflow-y-auto md:border-b-0 md:border-r md:bg-gray-50/60 md:px-3 md:py-5 md:dark:bg-gray-950/40">
          <h2 id="settings-dialog-title" className="mb-3 flex items-center gap-2 px-1 text-lg font-semibold tracking-tight text-gray-900 dark:text-gray-100">
            <Settings className="h-5 w-5 text-gray-400" />Settings
          </h2>
          <nav aria-label="Settings" className="-mx-1 flex gap-1 overflow-x-auto pb-2 md:mx-0 md:flex-col md:gap-0 md:space-y-4 md:overflow-visible md:pb-0">
            {groups.map(group => (
              <div key={group.title} className="contents md:block">
                <p className="hidden px-3 pb-1 text-[11px] font-semibold uppercase tracking-wider text-gray-400 dark:text-gray-500 md:block">
                  {group.title}
                </p>
                <div className="contents md:block md:space-y-0.5">
                  {group.items.map(item => {
                    const active = pathMatches(item, location.pathname)
                    const Icon = item.icon
                    return (
                      <NavLink key={item.to} to={item.to} replace aria-current={active ? 'page' : undefined}
                        className={`flex shrink-0 items-center gap-2.5 rounded-lg px-3 py-1.5 text-sm font-medium transition-colors ${
                          active
                            ? 'bg-brand-100/60 text-brand-700 dark:bg-brand-500/15 dark:text-brand-300'
                            : 'text-gray-600 hover:bg-gray-100 hover:text-gray-900 dark:text-gray-400 dark:hover:bg-gray-800 dark:hover:text-gray-100'
                        }`}>
                        <Icon className="h-4 w-4" />{item.label}
                      </NavLink>
                    )
                  })}
                </div>
              </div>
            ))}
          </nav>
        </aside>
        {/* Pages are centred on their own; beside this list they line up on the left instead. */}
        <div className="min-w-0 flex-1 overflow-y-auto [&>.page]:mx-0">
          <Outlet />
        </div>
        <button type="button" onClick={close} aria-label="Close settings"
          className="absolute right-3 top-3 z-10 rounded-lg p-1.5 text-gray-500 transition-colors hover:bg-gray-100 hover:text-gray-900 dark:text-gray-400 dark:hover:bg-gray-800 dark:hover:text-gray-100">
          <X className="h-5 w-5" />
        </button>
      </section>
    </div>,
    document.body,
  )
}
