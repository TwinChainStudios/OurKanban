import React, { useRef, useState } from 'react'
import { FileJson, Loader2 } from 'lucide-react'
import { toast } from 'sonner'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@components/shared/ui/dialog'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import { Label } from '@components/shared/ui/label'
import { apiId, importProject, previewImport, type ImportPreview } from '@api/homeManagement/transferAPI'
import type { WorkGroup } from '@app-types/workgroup'

interface Props {
  group: WorkGroup
  open: boolean
  onOpenChange: (open: boolean) => void
  onImported: () => void
}

function count(n: number, one: string): string {
  return `${n} ${one}${n === 1 ? '' : 's'}`
}

/** Creates a project from an exported file, after showing what is in it and asking who its people are. */
export const ImportProjectDialog: React.FC<Props> = ({ group, open, onOpenChange, onImported }) => {
  const picker = useRef<HTMLInputElement>(null)
  const [preview, setPreview] = useState<ImportPreview | null>(null)
  const [name, setName] = useState('')
  const [people, setPeople] = useState<Record<string, string>>({})
  const [busy, setBusy] = useState<'reading' | 'importing' | null>(null)

  function close() {
    onOpenChange(false)
    setPreview(null)
  }

  async function read(file: File) {
    setBusy('reading')
    try {
      const read = await previewImport(group.id, file)
      setPreview(read)
      setName(read.wouldCreate.name ?? '')
      setPeople(Object.fromEntries(read.people.flatMap((p) => (p.suggestedUserId ? [[p.id, p.suggestedUserId]] : []))))
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to read the file')
    } finally {
      setBusy(null)
    }
  }

  async function submit() {
    if (!preview) return
    setBusy('importing')
    const chosen = Object.fromEntries(Object.entries(people).filter(([, userId]) => userId))
    try {
      const { created, warnings } = await importProject(group.id, preview.fileId, name.trim(), chosen)
      if (warnings.length > 0) {
        toast.warning('Project imported, but some things were left out', { description: warnings.join(', '), duration: 15000 })
      } else {
        toast.success('Project imported', {
          description: created.temporaryNames > 0 ? 'You can assign its temporary names to members from the project’s menu.' : undefined,
        })
      }
      close()
      onImported()
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to import the project')
    } finally {
      setBusy(null)
    }
  }

  const contents = preview?.wouldCreate

  return (
    <Dialog open={open} onOpenChange={(next) => !next && !busy && close()}>
      <DialogContent className="border-border bg-background text-foreground sm:max-w-lg" data-testid="import-project-dialog">
        <DialogHeader>
          <DialogTitle className="font-heading text-2xl font-medium tracking-tight">Import a project</DialogTitle>
          <DialogDescription className="text-muted-foreground">
            {contents
              ? `${count(contents.columns, 'column')}, ${count(contents.tasks, 'task')}, ${count(contents.events, 'event')} and ${count(contents.blackboards, 'blackboard')}.`
              : `Choose a file made with “Export” in OurKanban. It becomes a new project in ${group.name}.`}
          </DialogDescription>
        </DialogHeader>

        <input
          ref={picker}
          type="file"
          accept=".json,application/json"
          className="hidden"
          data-testid="import-project-file"
          onChange={(e) => {
            const file = e.target.files?.[0]
            e.target.value = '' // so the same file can be chosen again
            if (file) void read(file)
          }}
        />

        {!preview ? (
          <button
            type="button"
            disabled={busy !== null}
            onClick={() => picker.current?.click()}
            className="flex flex-col items-center gap-3 rounded-xl border border-dashed border-border bg-card/40 p-8 text-sm text-muted-foreground hover:border-border-hover hover:text-foreground disabled:pointer-events-none"
          >
            {busy ? <Loader2 className="h-6 w-6 animate-spin" /> : <FileJson className="h-6 w-6" />}
            {busy ? 'Reading the file…' : 'Choose a file'}
          </button>
        ) : (
          <>
            <div className="space-y-2">
              <Label htmlFor="import-project-name">Project name</Label>
              <Input
                id="import-project-name"
                value={name}
                maxLength={200}
                onChange={(e) => setName(e.target.value)}
                className="border-border bg-card/60 text-foreground-secondary focus-visible:ring-ring"
                data-testid="import-project-name"
              />
            </div>

            {preview.people.length > 0 && (
              <div className="space-y-2">
                <p className="text-sm font-medium">Who is who</p>
                <p className="text-xs text-muted-foreground">
                  Anyone who isn’t in {group.name} keeps their tasks and comments under a temporary name. You can assign it to a member later.
                </p>
                <ul className="max-h-60 space-y-2 overflow-y-auto pr-1">
                  {preview.people.map((person) => (
                    <li key={person.id} className="flex items-center justify-between gap-3">
                      <span className="min-w-0 truncate text-sm text-foreground-secondary" title={person.username ?? undefined}>
                        {person.name}
                      </span>
                      <select
                        value={people[person.id] ?? ''}
                        onChange={(e) => setPeople({ ...people, [person.id]: e.target.value })}
                        aria-label={`Who ${person.name} is`}
                        className="w-1/2 shrink-0 rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
                      >
                        <option value="">Temporary name</option>
                        {group.members.map((m) => (
                          <option key={m.id} value={apiId('usr', m.id)}>
                            {m.username}
                          </option>
                        ))}
                      </select>
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </>
        )}

        <DialogFooter>
          <Button variant="ghost" onClick={close} disabled={busy !== null} className="text-muted-foreground hover:bg-accent hover:text-accent-foreground">
            Cancel
          </Button>
          {preview && (
            <Button
              onClick={() => void submit()}
              disabled={busy !== null || !name.trim()}
              className="bg-primary text-primary-foreground hover:bg-primary/90"
              data-testid="import-project-submit"
            >
              {busy && <Loader2 className="mr-2 h-4 w-4 animate-spin" />}
              {busy ? 'Importing…' : 'Import'}
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
