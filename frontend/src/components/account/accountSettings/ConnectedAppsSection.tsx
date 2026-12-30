import { useEffect, useState } from 'react'
import { toast } from 'sonner'
import { Button } from '@components/shared/ui/button'
import { Label } from '@components/shared/ui/label'
import { disconnectApp, listConnectedApps, type ConnectedApp } from '@api/account/oauthAPI'

function when(iso: string | null): string {
  return iso ? new Date(iso).toLocaleDateString() : 'never'
}

/** Apps such as Claude that the user connected by signing in, with a way to disconnect them. */
export function ConnectedAppsSection() {
  const [apps, setApps] = useState<ConnectedApp[] | null>(null)

  useEffect(() => {
    listConnectedApps().then(setApps).catch(() => setApps([]))
  }, [])

  const handleDisconnect = async (app: ConnectedApp) => {
    try {
      await disconnectApp(app.id)
      setApps((a) => (a ?? []).filter((x) => x.id !== app.id))
      toast.success(`Disconnected ${app.appName}`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Could not disconnect the app')
    }
  }

  return (
    <section className="space-y-3 border-t border-border pt-6" data-testid="settings-connected-apps">
      <Label className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Connected apps</Label>
      <p className="text-xs text-muted-foreground">
        To use OurKanban from Claude, add a custom connector there with this address:{' '}
        <code className="break-all font-mono text-foreground-secondary">{window.location.origin}/api/v1/mcp</code>.{' '}
        <a href="/docs/api#claude-connector" target="_blank" rel="noreferrer" className="underline hover:text-foreground">
          See the steps
        </a>
      </p>
      {apps === null ? (
        <p className="text-xs text-muted-foreground">Loading apps...</p>
      ) : apps.length === 0 ? (
        <p className="text-xs text-muted-foreground">No connected apps.</p>
      ) : (
        <ul className="divide-y divide-border rounded-md border border-border">
          {apps.map((app) => (
            <li key={app.id} className="flex items-center justify-between gap-3 px-3 py-2">
              <div className="min-w-0">
                <p className="truncate text-sm text-foreground-secondary">{app.appName}</p>
                <p className="truncate text-[11px] text-muted-foreground">
                  {app.scopes.includes('write') ? 'Read and write' : 'Read only'} · connected {when(app.createdAt)} · used {when(app.lastUsedAt)}
                </p>
              </div>
              <Button type="button" variant="ghost" onClick={() => handleDisconnect(app)} className="shrink-0 text-xs text-muted-foreground hover:text-foreground">
                Disconnect
              </Button>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
