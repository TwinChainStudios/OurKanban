import { useState, type ReactNode } from 'react'
import { X } from 'lucide-react'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'

interface Props {
  date: string
  onDateChange: (date: string) => void
  onCreate: (title: string) => void
  onClose: () => void
  /** More fields, for example the project it goes in. */
  children?: ReactNode
  className?: string
}

/** Side panel to add an event to the calendar. */
export function NewEventPanel({ date, onDateChange, onCreate, onClose, children, className = '' }: Props) {
  const [title, setTitle] = useState('')

  return (
    <div data-task-sidebar="true" data-part="panel" className={`w-80 shrink-0 h-full rounded-xl border border-event/50 bg-background p-5 flex flex-col justify-between overflow-y-auto z-10 ${className}`}>
      <div>
        <div className="flex items-center justify-between border-b border-border pb-3">
          <span className="text-xs font-semibold uppercase tracking-wider text-event-text">New Event</span>
          <button onClick={onClose} aria-label="Close" className="rounded-full p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground">
            <X className="h-4 w-4" />
          </button>
        </div>
        <div className="mt-4 space-y-4">
          <div>
            <label className="text-xs font-medium text-muted-foreground">Title</label>
            <Input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              autoFocus
              placeholder="Event title"
              className="mt-1 border-border bg-card text-foreground-secondary"
            />
          </div>
          <div>
            <label className="text-xs font-medium text-muted-foreground">Date</label>
            <Input type="date" value={date} onChange={(e) => onDateChange(e.target.value)} className="mt-1 border-border bg-card text-foreground-secondary" />
          </div>
          {children}
        </div>
      </div>
      <Button onClick={() => onCreate(title.trim())} disabled={!title.trim() || !date} className="mt-4 w-full bg-event text-event-foreground hover:bg-event/90">
        Create event
      </Button>
    </div>
  )
}
