import { useEffect, useState } from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { toast } from 'sonner'
import { Logo } from '@components/shared/Logo'
import { Button } from '@components/shared/ui/button'
import { useAuth } from '@context/AuthContext'
import { decideConsent, getConsentInfo, type ConsentDecision, type ConsentInfo } from '@api/account/oauthAPI'

/** Consent screen: an app such as Claude sends the user here to ask for access to their account. */
export default function OAuthAuthorizePage() {
  const { isAuthenticated, user, logout } = useAuth()
  const { pathname, search } = useLocation()
  const [info, setInfo] = useState<ConsentInfo | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [access, setAccess] = useState<'read' | 'write'>('write')
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (!isAuthenticated) return
    let current = true
    getConsentInfo(new URLSearchParams(search))
      .then((i) => {
        if (!current) return
        setInfo(i)
        setAccess(i.canWrite ? 'write' : 'read')
      })
      .catch((err) => {
        if (current) setError(err instanceof Error ? err.message : 'Something went wrong')
      })
    return () => { current = false }
  }, [isAuthenticated, search])

  if (!isAuthenticated) {
    return <Navigate to={`/login?next=${encodeURIComponent(pathname + search)}`} replace />
  }

  async function decide(decision: ConsentDecision) {
    setBusy(true)
    try {
      const { redirectTo } = await decideConsent(new URLSearchParams(search), decision)
      window.location.assign(redirectTo)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Something went wrong')
      setBusy(false)
    }
  }

  return (
    <div className="min-h-screen bg-background text-foreground">
      <main className="mx-auto flex max-w-md flex-col px-4 py-10 sm:px-6 sm:py-16">
        <Logo size="sm" />
        {error ? (
          <div className="mt-10" data-testid="oauth-error">
            <h1 className="font-heading text-3xl font-light tracking-tighter">This app can't connect</h1>
            <p className="mt-3 text-sm text-muted-foreground">{error}</p>
          </div>
        ) : !info ? (
          <p className="mt-10 text-sm text-muted-foreground">Checking the app...</p>
        ) : (
          <div className="mt-10 space-y-6" data-testid="oauth-consent">
            <div>
              <h1 className="break-words font-heading text-3xl font-light tracking-tighter">
                Connect {info.appName} to OurKanban?
              </h1>
              <p className="mt-3 text-sm text-muted-foreground">
                Signed in as <strong className="text-foreground-secondary">{user?.username}</strong>.{' '}
                <button type="button" onClick={logout} className="underline underline-offset-4 hover:text-foreground" data-testid="oauth-switch-account">
                  Use another account
                </button>
              </p>
            </div>

            <fieldset className="space-y-2" disabled={busy}>
              <legend className="mb-2 text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Access</legend>
              {info.canWrite && (
                <AccessOption checked={access === 'write'} onSelect={() => setAccess('write')} title="Read and write"
                  detail="See everything you can see, and create, edit, move and delete tasks, events, blackboards and members as you." />
              )}
              <AccessOption checked={access === 'read'} onSelect={() => setAccess('read')} title="Read only"
                detail="See your groups, projects and tasks, without changing anything." />
            </fieldset>

            <p className="text-xs text-muted-foreground">
              It can't change your password, or delete groups or projects. You can disconnect it at any time in Account settings.
            </p>

            <div className="rounded-md border border-border bg-card/60 p-3 text-xs text-muted-foreground" data-testid="oauth-destination">
              {info.local
                ? <>You'll be sent back to an app on <strong className="text-foreground">this computer</strong>. Continue only if you just started connecting it yourself.</>
                : <>You'll be sent back to <strong className="break-all text-foreground">{info.redirectHost}</strong>. Continue only if you recognise that address.</>}
              {info.verifiedHost
                ? <> The app is identified by <strong className="break-all text-foreground">{info.verifiedHost}</strong>.</>
                : <> The app chose its own name, and OurKanban has not checked it.</>}
            </div>

            <div className="flex gap-3">
              <Button type="button" variant="outline" disabled={busy} onClick={() => decide('deny')} className="h-11 flex-1 rounded-full" data-testid="oauth-deny">
                Cancel
              </Button>
              <Button type="button" disabled={busy} onClick={() => decide(access)} className="h-11 flex-1 rounded-full bg-primary text-primary-foreground hover:bg-primary/90" data-testid="oauth-allow">
                {busy ? 'Connecting...' : 'Connect'}
              </Button>
            </div>
          </div>
        )}
      </main>
    </div>
  )
}

function AccessOption({ checked, onSelect, title, detail }: { checked: boolean; onSelect: () => void; title: string; detail: string }) {
  return (
    <label className="flex cursor-pointer gap-3 rounded-md border border-border bg-card/60 p-3">
      <input type="radio" name="access" checked={checked} onChange={onSelect} className="mt-1 accent-primary" />
      <span>
        <span className="block text-sm text-foreground">{title}</span>
        <span className="block text-xs text-muted-foreground">{detail}</span>
      </span>
    </label>
  )
}
