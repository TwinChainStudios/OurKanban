import React, { useEffect, useState } from 'react'
import { toast } from 'sonner'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import { Label } from '@components/shared/ui/label'
import { createApiKey, listApiKeys, revokeApiKey, type ApiKey } from '@api/account/apiKeysAPI'

const PRESETS: { id: string; label: string; scopes: string[] }[] = [
  { id: 'read', label: 'Read only', scopes: ['read'] },
  { id: 'write', label: 'Read and write', scopes: ['write'] },
  { id: 'full', label: 'Full access', scopes: ['write', 'admin', 'webhooks:manage'] },
]

const EXPIRY: { id: string; label: string; days: number | null }[] = [
  { id: '30', label: '30 days', days: 30 },
  { id: '90', label: '90 days', days: 90 },
  { id: '365', label: '1 year', days: 365 },
  { id: 'never', label: 'Never', days: null },
]

function when(iso: string | null): string {
  return iso ? new Date(iso).toLocaleDateString() : 'never'
}

/** Create and revoke personal API keys for the public API (/api/v1). */
export function ApiKeysSection() {
  const [keys, setKeys] = useState<ApiKey[] | null>(null)
  const [name, setName] = useState('')
  const [preset, setPreset] = useState('read')
  const [expiry, setExpiry] = useState('90')
  const [busy, setBusy] = useState(false)
  const [secret, setSecret] = useState<string | null>(null)

  useEffect(() => {
    listApiKeys().then(setKeys).catch(() => setKeys([]))
  }, [])

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!name.trim()) return
    setBusy(true)
    try {
      const days = EXPIRY.find((x) => x.id === expiry)?.days ?? null
      const expiresAt = days ? new Date(Date.now() + days * 86_400_000).toISOString() : null
      const scopes = PRESETS.find((p) => p.id === preset)?.scopes ?? ['read']
      const created = await createApiKey(name.trim(), scopes, expiresAt)
      setSecret(created.secret ?? null)
      setKeys((k) => [{ ...created, secret: undefined }, ...(k ?? [])])
      setName('')
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Could not create the key')
    } finally {
      setBusy(false)
    }
  }

  const handleRevoke = async (key: ApiKey) => {
    try {
      await revokeApiKey(key.id)
      setKeys((k) => (k ?? []).filter((x) => x.id !== key.id))
      toast.success(`Revoked "${key.name}"`)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Could not revoke the key')
    }
  }

  const copy = async () => {
    if (!secret) return
    await navigator.clipboard.writeText(secret)
    toast.success('Copied to clipboard')
  }

  return (
    <section className="space-y-3 border-t border-border pt-6" data-testid="settings-api-keys">
      <div className="flex items-baseline justify-between">
        <Label className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">API keys</Label>
        <a href="/docs/api" target="_blank" rel="noreferrer" className="text-xs text-muted-foreground underline hover:text-foreground">
          API docs
        </a>
      </div>
      <p className="text-xs text-muted-foreground">
        Keys let scripts and AI agents use your account through the public API. They can do anything the chosen access allows, so keep them secret.
      </p>

      {secret && (
        <div className="space-y-2 rounded-md border border-border bg-card/60 p-3">
          <p className="text-xs text-foreground-secondary">Copy your new key now. It won't be shown again.</p>
          <div className="flex gap-2">
            <Input readOnly value={secret} className="font-mono text-xs" onFocus={(e) => e.currentTarget.select()} data-testid="settings-api-key-secret" />
            <Button type="button" onClick={copy} className="bg-primary text-primary-foreground hover:bg-primary/90">Copy</Button>
          </div>
          <button type="button" onClick={() => setSecret(null)} className="text-xs text-muted-foreground hover:text-foreground">Done</button>
        </div>
      )}

      <form onSubmit={handleCreate} className="space-y-2">
        <Input
          placeholder="Key name, e.g. My script"
          value={name}
          maxLength={100}
          onChange={(e) => setName(e.target.value)}
          className="border-border bg-card/60 text-foreground-secondary placeholder:text-muted-foreground-subtle focus-visible:ring-zinc-500"
          data-testid="settings-api-key-name"
        />
        <div className="flex flex-col gap-2 sm:flex-row">
          <select
            value={preset}
            onChange={(e) => setPreset(e.target.value)}
            className="h-9 w-full min-w-0 rounded-md sm:flex-1 border border-border bg-card/60 px-2 text-sm text-foreground-secondary"
            aria-label="Access"
          >
            {PRESETS.map((p) => <option key={p.id} value={p.id}>{p.label}</option>)}
          </select>
          <select
            value={expiry}
            onChange={(e) => setExpiry(e.target.value)}
            className="h-9 w-full rounded-md sm:w-auto border border-border bg-card/60 px-2 text-sm text-foreground-secondary"
            aria-label="Expires"
          >
            {EXPIRY.map((x) => <option key={x.id} value={x.id}>{x.label}</option>)}
          </select>
        </div>
        {preset === 'full' && (
          <p className="text-xs text-muted-foreground">Includes deleting groups and projects, and managing webhooks.</p>
        )}
        <Button type="submit" disabled={busy || !name.trim()} className="w-full bg-primary text-primary-foreground hover:bg-primary/90">
          {busy ? 'Creating...' : 'Create API key'}
        </Button>
      </form>

      {keys === null ? (
        <p className="text-xs text-muted-foreground">Loading keys...</p>
      ) : keys.length === 0 ? (
        <p className="text-xs text-muted-foreground">No API keys yet.</p>
      ) : (
        <ul className="divide-y divide-border rounded-md border border-border">
          {keys.map((k) => (
            <li key={k.id} className="flex items-center justify-between gap-3 px-3 py-2">
              <div className="min-w-0">
                <p className="truncate text-sm text-foreground-secondary">{k.name}</p>
                <p className="break-words font-mono text-[11px] text-muted-foreground">
                  {k.prefix}… · {k.scopes.join(', ')} · used {when(k.lastUsedAt)} · expires {when(k.expiresAt)}
                </p>
              </div>
              <Button type="button" variant="ghost" onClick={() => handleRevoke(k)} className="shrink-0 text-xs text-muted-foreground hover:text-foreground">
                Revoke
              </Button>
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}
