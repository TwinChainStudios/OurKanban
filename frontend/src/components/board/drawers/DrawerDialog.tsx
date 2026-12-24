import { useState, type FormEvent } from 'react'
import type { DrawerData } from '@app-types/drawer'
import { Button } from '@components/shared/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@components/shared/ui/dialog'
import { Input } from '@components/shared/ui/input'

interface Props {
  title: string
  submitText: string
  initial: DrawerData
  /** Resolves to false when it could not be saved, to keep the dialog open. */
  onSubmit: (data: DrawerData) => Promise<boolean>
  onClose: () => void
}

const FIELD_CLASS = 'mt-1 border-border bg-card/60 text-foreground-secondary focus-visible:ring-ring'

/** Name and dates of a drawer. Mount it to open it. */
export function DrawerDialog({ title, submitText, initial, onSubmit, onClose }: Props) {
  const [name, setName] = useState(initial.name)
  const [startDate, setStartDate] = useState(initial.startDate ?? '')
  const [endDate, setEndDate] = useState(initial.endDate ?? '')
  const [busy, setBusy] = useState(false)
  const wrongDates = Boolean(startDate && endDate && endDate < startDate)

  async function submit(e: FormEvent) {
    e.preventDefault()
    if (busy || !name.trim() || wrongDates) return
    setBusy(true)
    const saved = await onSubmit({ name: name.trim(), startDate: startDate || null, endDate: endDate || null })
    setBusy(false)
    if (saved) onClose()
  }

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="border-border bg-background text-foreground sm:max-w-md" data-testid="drawer-dialog">
        <form onSubmit={submit} className="space-y-4">
          <DialogHeader>
            <DialogTitle className="font-heading text-2xl font-medium tracking-tight">{title}</DialogTitle>
            <DialogDescription className="text-muted-foreground">
              A drawer holds a set of tasks, for example the ones of a sprint. The dates are optional.
            </DialogDescription>
          </DialogHeader>
          <label className="block text-xs font-medium text-muted-foreground">
            Name
            <Input
              value={name}
              maxLength={80}
              autoFocus
              onFocus={(e) => e.target.select()}
              onChange={(e) => setName(e.target.value)}
              className={FIELD_CLASS}
              data-testid="drawer-name"
            />
          </label>
          <div className="grid grid-cols-2 gap-3">
            <label className="block text-xs font-medium text-muted-foreground">
              Start date
              <Input type="date" value={startDate} onChange={(e) => setStartDate(e.target.value)} className={FIELD_CLASS} data-testid="drawer-start" />
            </label>
            <label className="block text-xs font-medium text-muted-foreground">
              End date
              <Input type="date" value={endDate} onChange={(e) => setEndDate(e.target.value)} className={FIELD_CLASS} data-testid="drawer-end" />
            </label>
          </div>
          {wrongDates && <p className="text-xs text-destructive">The end date is before the start date.</p>}
          <DialogFooter>
            <Button type="button" variant="ghost" onClick={onClose} className="text-muted-foreground hover:bg-accent hover:text-accent-foreground">
              Cancel
            </Button>
            <Button
              type="submit"
              disabled={busy || !name.trim() || wrongDates}
              className="bg-primary text-primary-foreground hover:bg-primary/90"
              data-testid="drawer-submit"
            >
              {submitText}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  )
}
