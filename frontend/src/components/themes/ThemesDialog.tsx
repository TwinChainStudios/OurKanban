import { useCallback, useEffect, useRef, useState } from 'react'
import { Check, Download, Trash2, Upload } from 'lucide-react'
import { toast } from 'sonner'
import { deleteTheme, downloadTheme, listThemes, setActiveTheme, uploadTheme } from '@api/board/themeAPI'
import { ConfirmActionDialog } from '@components/homeManagement/ConfirmActionDialog'
import { Button } from '@components/shared/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@components/shared/ui/dialog'
import { neverShowThemes, showThemeHere, useThemePreferences } from '@lib/themePreferences'
import type { ProjectTheme } from '@app-types/theme'

interface Props {
  projectId: number
  open: boolean
  onOpenChange: (open: boolean) => void
  activeId: string | null
  /** The active theme may be another one. */
  onChanged: () => Promise<void>
}

const ICON_BUTTON = 'rounded-md p-2 text-muted-foreground hover:bg-accent hover:text-accent-foreground disabled:opacity-40'

export function ThemesDialog({ projectId, open, onOpenChange, activeId, onChanged }: Props) {
  const [themes, setThemes] = useState<ProjectTheme[] | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [deleting, setDeleting] = useState<ProjectTheme | null>(null)
  const inputRef = useRef<HTMLInputElement>(null)
  const preferences = useThemePreferences()

  const load = useCallback(async () => {
    try {
      setThemes(await listThemes(projectId))
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Could not load the themes')
    }
  }, [projectId])

  // Again when someone else changes the theme while it is open.
  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- it sets state after a request
    if (open) void load()
  }, [open, load, activeId])

  async function run(action: () => Promise<unknown>) {
    setBusy(true)
    setError(null)
    try {
      await action()
      await Promise.all([load(), onChanged()])
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Something went wrong')
    } finally {
      setBusy(false)
    }
  }

  const use = (id: string | null) => run(() => setActiveTheme(projectId, id))

  return (
    <>
      <Dialog open={open} onOpenChange={onOpenChange}>
        <DialogContent className="max-h-[90dvh] overflow-y-auto bg-background text-foreground" data-testid="themes-dialog">
          <DialogHeader>
            <DialogTitle className="font-heading text-2xl font-medium tracking-tight">Themes</DialogTitle>
            <DialogDescription>
              A theme changes how this project looks for everyone in it. Upload a .zip or a .css file.{' '}
              <a href="/docs/api#themes" target="_blank" rel="noreferrer" className="underline hover:text-foreground">
                How to make one
              </a>
              {' · '}
              <a href="/theme-template.zip" download className="underline hover:text-foreground">
                Example
              </a>
            </DialogDescription>
          </DialogHeader>

          <fieldset className="flex flex-col gap-2 rounded-lg border border-border p-3 text-sm">
            <legend className="px-1 text-xs text-muted-foreground">Only for you, in this browser</legend>
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={!preferences.never && !preferences.off.includes(projectId)}
                onChange={(e) => showThemeHere(projectId, e.target.checked)}
                data-testid="theme-show-here"
              />
              Show this project's theme
            </label>
            <label className="flex items-center gap-2">
              <input
                type="checkbox"
                checked={preferences.never}
                onChange={(e) => neverShowThemes(e.target.checked)}
                data-testid="theme-never"
              />
              Never show themes, in any project
            </label>
          </fieldset>

          {error && (
            <p className="break-words rounded-md border border-destructive/40 bg-destructive/10 p-3 text-sm text-destructive" role="alert" data-testid="theme-error">
              {error}
            </p>
          )}

          <ul className="divide-y divide-border rounded-lg border border-border" data-testid="theme-list">
            <li>
              <ThemeRow name="Normal look" detail="No theme" active={activeId === null} disabled={busy} onUse={() => use(null)} />
            </li>
            {themes?.map((theme) => (
              <li key={theme.id} className="flex items-center">
                <ThemeRow
                  name={theme.name}
                  detail={[theme.uploadedBy, new Date(theme.createdAt).toLocaleDateString()].filter(Boolean).join(' · ')}
                  active={theme.id === activeId}
                  disabled={busy}
                  onUse={() => use(theme.id)}
                />
                <button
                  type="button"
                  className={ICON_BUTTON}
                  aria-label={`Download ${theme.name}`}
                  onClick={() => downloadTheme(projectId, theme).catch((err) => setError(err.message))}
                >
                  <Download className="h-4 w-4" />
                </button>
                <button type="button" className={`mr-1 ${ICON_BUTTON}`} aria-label={`Delete ${theme.name}`} disabled={busy} onClick={() => setDeleting(theme)}>
                  <Trash2 className="h-4 w-4" />
                </button>
              </li>
            ))}
          </ul>

          <input
            ref={inputRef}
            type="file"
            accept=".zip,.css"
            className="hidden"
            data-testid="theme-file"
            onChange={(e) => {
              const file = e.target.files?.[0]
              e.target.value = ''
              if (!file) return
              void run(async () => {
                const theme = await uploadTheme(projectId, file)
                toast.success(`"${theme.name}" is now the theme of this project`)
              })
            }}
          />
          <Button onClick={() => inputRef.current?.click()} disabled={busy} className="bg-primary text-primary-foreground hover:bg-primary/90">
            <Upload className="mr-2 h-4 w-4" />
            {busy ? 'Working...' : 'Upload theme'}
          </Button>
        </DialogContent>
      </Dialog>

      <ConfirmActionDialog
        open={deleting !== null}
        onOpenChange={(isOpen) => !isOpen && setDeleting(null)}
        title="Delete theme"
        description={`"${deleting?.name}" will be removed from the list for everyone. Download it first if you want to keep it.`}
        confirmText="Delete"
        onConfirm={async () => {
          await deleteTheme(projectId, deleting!.id)
          await Promise.all([load(), onChanged()])
        }}
      />
    </>
  )
}

function ThemeRow({ name, detail, active, disabled, onUse }: { name: string; detail: string; active: boolean; disabled: boolean; onUse: () => void }) {
  return (
    <button
      type="button"
      onClick={onUse}
      disabled={disabled || active}
      aria-pressed={active}
      className="flex w-full min-w-0 flex-1 items-center gap-3 px-3 py-2.5 text-left enabled:hover:bg-accent/60"
    >
      <Check className={`h-4 w-4 shrink-0 ${active ? '' : 'invisible'}`} />
      <span className="min-w-0 flex-1">
        <span className="block truncate text-sm font-medium">{name}</span>
        <span className="block truncate text-xs text-muted-foreground">{detail}</span>
      </span>
      <span className="shrink-0 text-xs text-muted-foreground">{active ? 'In use' : 'Use'}</span>
    </button>
  )
}
