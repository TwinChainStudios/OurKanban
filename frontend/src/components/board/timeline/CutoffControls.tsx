import { useState } from 'react'
import { CalendarClock, ChevronDown } from 'lucide-react'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'
import { shortDate } from '@lib/timeline'
import {
  CUTOFF_PRESETS,
  CUTOFF_UNITS,
  DEFAULT_CUSTOM,
  MAX_CUTOFF_AMOUNT,
  isAmount,
  nearestEvents,
  type Cutoff,
  type CutoffUnit,
  type DatedEvent,
} from '@lib/timelineCutoff'
import { Choice } from '../Choice'

interface Props {
  cutoff: Cutoff
  onChange: (cutoff: Cutoff) => void
  events: DatedEvent[]
  now: number
}

/** Picks from when tasks are shown: a time before today, or the date of an event. */
export function CutoffControls({ cutoff, onChange, events, now }: Props) {
  return (
    <div className="mb-3 flex shrink-0 flex-wrap items-center gap-2 max-md:mb-2" data-testid="timeline-cutoff">
      <Choice
        compact
        label="Show from"
        options={CUTOFF_PRESETS}
        value={cutoff.kind === 'event' ? null : cutoff.kind}
        onChange={(kind) => onChange(kind === 'custom' ? DEFAULT_CUSTOM : { kind })}
        testId="timeline-cutoff-preset"
      />
      {cutoff.kind === 'custom' && <CustomTime amount={cutoff.amount} unit={cutoff.unit} onChange={onChange} />}
      <EventMenu cutoff={cutoff} onChange={onChange} events={events} now={now} />
    </div>
  )
}

const FIELD =
  'h-8 rounded-full border border-border bg-transparent px-3 text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring max-md:h-9'

function CustomTime({ amount, unit, onChange }: { amount: number; unit: CutoffUnit; onChange: (cutoff: Cutoff) => void }) {
  // What is being written, which may not be a valid amount yet.
  const [text, setText] = useState(String(amount))

  return (
    <div className="flex items-center gap-1.5 text-xs text-muted-foreground max-md:order-last max-md:w-full">
      <input
        type="number"
        inputMode="numeric"
        min={0}
        max={MAX_CUTOFF_AMOUNT}
        value={text}
        onChange={(e) => {
          setText(e.target.value)
          const next = Number(e.target.value)
          if (e.target.value !== '' && isAmount(next)) onChange({ kind: 'custom', amount: next, unit })
        }}
        onBlur={() => setText(String(amount))}
        aria-label="How long ago"
        className={`w-20 ${FIELD}`}
      />
      <select
        value={unit}
        onChange={(e) => onChange({ kind: 'custom', amount, unit: e.target.value as CutoffUnit })}
        aria-label="Unit of time"
        className={FIELD}
      >
        {CUTOFF_UNITS.map((option) => (
          <option key={option} value={option} className="bg-background">
            {option}
          </option>
        ))}
      </select>
      ago
    </div>
  )
}

function EventMenu({ cutoff, onChange, events, now }: Props) {
  const nearest = nearestEvents(events, now)
  const selected = cutoff.kind === 'event' ? events.find((event) => event.id === cutoff.eventId) : undefined

  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger
        disabled={nearest.length === 0}
        title={nearest.length === 0 ? 'There are no events yet' : selected?.title}
        className={`flex h-8 min-w-0 max-w-[18rem] items-center gap-1.5 rounded-full border px-3 text-xs transition outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring disabled:opacity-50 max-md:h-9 max-md:max-w-[45%] ${
          selected
            ? 'border-foreground/40 bg-accent text-accent-foreground'
            : 'border-border text-muted-foreground hover:border-border-hover hover:text-foreground-secondary'
        }`}
        data-testid="timeline-cutoff-event"
      >
        <CalendarClock className="h-3.5 w-3.5 shrink-0" />
        <span className="truncate">{selected ? selected.title : 'From an event'}</span>
        <ChevronDown className="h-3.5 w-3.5 shrink-0 opacity-60" />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" collisionPadding={8} className="max-h-80 w-72 overflow-y-auto">
        <DropdownMenuLabel className="text-xs font-medium text-muted-foreground">Events closest to today</DropdownMenuLabel>
        <DropdownMenuRadioGroup
          value={selected?.id ?? ''}
          onValueChange={(eventId) => onChange({ kind: 'event', eventId })}
        >
          {nearest.map(({ event, day }) => (
            <DropdownMenuRadioItem key={event.id} value={event.id} className="gap-2">
              <span className="min-w-0 flex-1 truncate">{event.title}</span>
              <span className="text-xs tabular-nums text-muted-foreground">{shortDate(day)}</span>
            </DropdownMenuRadioItem>
          ))}
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
