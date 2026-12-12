import { type FormEvent, useEffect, useState } from 'react'
import QRCode from 'qrcode'
import { authApi } from '@/api/auth'
import { Button } from '@/components/ui/Button'
import { OtpInput } from '@/components/ui/OtpInput'
import { RecoveryCodesPanel } from './RecoveryCodesPanel'
import type { MfaSetup } from '@/types'

/**
 * Enrols an authenticator app: scan the QR code, prove a code from it, then save recovery codes.
 * The QR code is drawn in the browser, so the secret is never sent to any other service.
 * Setting up the first authenticator needs nothing more than being signed in; replacing one asks
 * the user to confirm their password first (the step-up dialog) and for a code from the current
 * authenticator (or a recovery code), so a password alone cannot swap the second factor.
 */
export function TwoStepSetup({ onFinished, onCancel, replacing = false }: {
  onFinished: () => void
  onCancel?: () => void
  replacing?: boolean
}) {
  const [currentCode, setCurrentCode] = useState('')
  const [setup, setSetup] = useState<MfaSetup | null>(null)
  const [qr, setQr] = useState('')
  const [code, setCode] = useState('')
  const [codes, setCodes] = useState<string[] | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const [showSecret, setShowSecret] = useState(false)

  async function start() {
    setError('')
    setBusy(true)
    try {
      setSetup(await authApi.setupMfa(replacing ? currentCode.trim() : undefined))
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not start setup')
    } finally {
      setBusy(false)
    }
  }

  useEffect(() => {
    if (!setup) return
    QRCode.toDataURL(setup.provisioningUri, { margin: 1, width: 200, errorCorrectionLevel: 'M' })
      .then(setQr)
      .catch(() => setQr(''))
  }, [setup])

  function handleSubmit(e: FormEvent) {
    e.preventDefault()
    confirm(code)
  }

  async function confirm(entered: string) {
    if (busy) return
    setError('')
    setBusy(true)
    try {
      const result = await authApi.confirmMfa(entered)
      setCodes(result.codes)
      setSetup(null)
    } catch (err) {
      setError(err instanceof Error ? err.message : 'That code did not work')
      setCode('')
    } finally {
      setBusy(false)
    }
  }

  if (codes) return <RecoveryCodesPanel codes={codes} onDone={onFinished} doneLabel="Finish" />

  if (!setup) {
    return (
      <div className="flex flex-col gap-3">
        <p className="text-sm text-gray-600 dark:text-gray-400">
          Use an authenticator app such as Google Authenticator, 1Password, Authy or Aegis. After your
          password, Jizza will ask for the 6-digit code it shows.
        </p>
        {replacing && (
          <label className="flex flex-col gap-1 text-sm text-gray-700 dark:text-gray-300">
            Code from your current authenticator app, or a recovery code
            <input value={currentCode} onChange={e => { setCurrentCode(e.target.value); setError('') }}
              autoComplete="one-time-code" maxLength={32}
              className="rounded-lg border border-gray-300 px-3 py-2 font-mono dark:border-gray-700 dark:bg-gray-900" />
          </label>
        )}
        {error && <p className="text-sm text-red-500">{error}</p>}
        <div className="flex gap-2">
          <Button type="button" loading={busy} disabled={replacing && currentCode.trim().length < 6} onClick={start}>Set up authenticator</Button>
          {onCancel && <Button type="button" variant="ghost" onClick={onCancel}>Cancel</Button>}
        </div>
      </div>
    )
  }

  return (
    <form onSubmit={handleSubmit} className="flex flex-col gap-4">
      <ol className="list-decimal space-y-1 pl-5 text-sm text-gray-600 dark:text-gray-400">
        <li>Scan this code with your authenticator app.</li>
        <li>Enter the 6-digit code it shows.</li>
      </ol>
      <div className="flex justify-center">
        {qr
          ? <img src={qr} alt="QR code for your authenticator app" className="h-48 w-48 rounded-lg bg-white p-2" />
          : <div className="h-48 w-48 animate-pulse rounded-lg bg-gray-100 dark:bg-gray-800" />}
      </div>
      <button type="button" className="text-left text-xs text-brand-600 hover:underline dark:text-brand-400"
        onClick={() => setShowSecret(s => !s)}>
        {showSecret ? 'Hide the setup key' : "Can't scan? Enter a setup key instead"}
      </button>
      {showSecret && (
        <code className="break-all rounded-lg bg-gray-50 p-3 text-center font-mono text-sm tracking-wider text-gray-800 dark:bg-gray-800/60 dark:text-gray-200">
          {setup.secret.replace(/(.{4})/g, '$1 ').trim()}
        </code>
      )}
      <OtpInput label="Code from the app" autoFocus error={error || undefined}
        value={code} onChange={c => { setCode(c); setError('') }} onComplete={confirm} />
      <div className="flex gap-2">
        <Button type="submit" loading={busy} disabled={code.length < 6}>Turn on</Button>
        {onCancel && <Button type="button" variant="ghost" onClick={onCancel}>Cancel</Button>}
      </div>
    </form>
  )
}
