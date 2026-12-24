import { useRef, useState } from 'react'
import { ChevronLeft, ChevronRight, GripVertical, Plus } from 'lucide-react'
import type { ProjectTags } from '@lib/projectTags'
import { buzz } from '@lib/buzz'
import { priorityStyle } from '@lib/priorityStyles'
import { useHoldToDrag, type Point } from '@hooks/useHoldToDrag'
import type { CalendarDay, CalendarEvent } from './CalendarView'
import type { Task } from './KanbanView'

type Item = { type: 'task'; item: Task } | { type: 'event'; item: CalendarEvent }

interface Props {
  title: string
  weekdays: string[]
  weeks: CalendarDay[][]
  today: string
  /** The day whose tasks and events are listed. */
  day: string
  /** Also changes the month when it is in another one. */
  onDayChange: (day: string) => void
  onMonthChange: (by: 1 | -1) => void
  tasks: Task[]
  events: CalendarEvent[]
  projects?: ProjectTags
  canMove: (item: Task | CalendarEvent) => boolean
  onSelectItem: (id: string, type: 'task' | 'event') => void
  /** Moves an item so that it starts on that day. */
  onReschedule: (type: 'task' | 'event', id: string, day: string) => void
  onCreateEvent?: (day: string) => void
}

const MAX_DOTS = 4
const SWIPE_PX = 60

const covers = (item: Task | CalendarEvent, day: string) => {
  const start = item.startDate || item.endDate
  return Boolean(start) && start <= day && (item.endDate || start) >= day
}

/** "Thursday 24 December" */
const dayName = (day: string) =>
  new Date(`${day}T00:00:00`).toLocaleDateString('en-GB', { weekday: 'long', day: 'numeric', month: 'long' })

const shortDay = (day: string) => new Date(`${day}T00:00:00`).toLocaleDateString('en-GB', { day: 'numeric', month: 'short' })

/** A month with a dot for each thing, and what there is on the chosen day below. Hold an item to take it to another day. */
export function PhoneCalendar({
  title,
  weekdays,
  weeks,
  today,
  day,
  onDayChange,
  onMonthChange,
  tasks,
  events,
  projects,
  canMove,
  onSelectItem,
  onReschedule,
  onCreateEvent,
}: Props) {
  const holdToDrag = useHoldToDrag()
  const [drag, setDrag] = useState<{ entry: Item; at: Point; over: string | null } | null>(null)
  const swipe = useRef<Point | null>(null)

  const itemsOn = (date: string): Item[] => [
    ...events.filter((e) => covers(e, date)).map((item) => ({ type: 'event' as const, item })),
    ...tasks.filter((t) => covers(t, date)).map((item) => ({ type: 'task' as const, item })),
  ]
  const dotOf = ({ type, item }: Item) => (type === 'event' ? 'bg-event' : priorityStyle(item.priority).dot)
  const listed = itemsOn(day)

  function startDrag(e: React.TouchEvent, entry: Item) {
    if (!canMove(entry.item)) return
    const dayAt = ({ x, y }: Point) => document.elementFromPoint(x, y)?.closest<HTMLElement>('[data-day]')?.dataset.day ?? null
    let over: string | null = null
    holdToDrag(e, {
      onStart: (at) => setDrag({ entry, at, over }),
      onMove: (at) => {
        const next = dayAt(at)
        if (next && next !== over) buzz()
        over = next
        setDrag({ entry, at, over })
      },
      onEnd: (at) => {
        setDrag(null)
        const target = at && dayAt(at)
        if (!target || target === (entry.item.startDate || entry.item.endDate)) return
        onReschedule(entry.type, entry.item.id, target)
        onDayChange(target)
      },
    })
  }

  const arrowClass = 'flex h-11 w-11 items-center justify-center rounded-full text-muted-foreground'

  return (
    <div className="flex min-h-0 flex-1 flex-col" data-testid="calendar-view" data-part="calendar">
      <div className="flex shrink-0 items-center">
        <h2 className="min-w-0 flex-1 truncate font-heading text-xl font-medium tracking-tight text-foreground-secondary">{title}</h2>
        <button
          type="button"
          onClick={() => onDayChange(today)}
          className="h-9 rounded-full border border-border px-3 text-xs text-foreground-secondary"
        >
          Today
        </button>
        <button type="button" onClick={() => onMonthChange(-1)} className={arrowClass} aria-label="Previous month">
          <ChevronLeft className="h-5 w-5" />
        </button>
        <button type="button" onClick={() => onMonthChange(1)} className={`${arrowClass} -mr-3`} aria-label="Next month">
          <ChevronRight className="h-5 w-5" />
        </button>
      </div>

      <div className="grid shrink-0 grid-cols-7 py-1 text-center text-[11px] font-medium text-muted-foreground">
        {weekdays.map((name) => (
          <span key={name}>{name}</span>
        ))}
      </div>

      <div
        className="grid shrink-0 touch-pan-y grid-cols-7 gap-0.5"
        onTouchStart={(e) => (swipe.current = { x: e.touches[0].clientX, y: e.touches[0].clientY })}
        onTouchEnd={(e) => {
          const from = swipe.current
          swipe.current = null
          if (!from) return
          const x = e.changedTouches[0].clientX - from.x
          const y = e.changedTouches[0].clientY - from.y
          if (Math.abs(x) > SWIPE_PX && Math.abs(x) > 2 * Math.abs(y)) onMonthChange(x < 0 ? 1 : -1)
        }}
      >
        {weeks.flat().map((cell) => {
          const items = itemsOn(cell.dateStr)
          const chosen = cell.dateStr === day
          return (
            <button
              key={cell.dateStr}
              type="button"
              data-day={cell.dateStr}
              data-part="calendar-day"
              data-today={cell.dateStr === today || undefined}
              aria-pressed={chosen}
              aria-label={`${dayName(cell.dateStr)}, ${items.length} ${items.length === 1 ? 'item' : 'items'}`}
              onClick={() => onDayChange(cell.dateStr)}
              className={`flex h-[clamp(2.5rem,calc(var(--app-height,100dvh)*0.062),3.5rem)] flex-col items-center justify-center gap-1 rounded-lg transition-colors ${
                drag?.over === cell.dateStr ? 'bg-primary/20 ring-2 ring-primary' : chosen ? 'bg-accent ring-1 ring-border-hover' : ''
              } ${cell.isCurrentMonth ? '' : 'opacity-40'}`}
            >
              <span
                className={`flex h-6 min-w-6 items-center justify-center rounded-full text-sm tabular-nums ${
                  cell.dateStr === today ? 'bg-primary font-semibold text-primary-foreground' : 'text-foreground-secondary'
                }`}
              >
                {cell.day}
              </span>
              <span className="flex h-1.5 gap-0.5">
                {items.slice(0, MAX_DOTS).map((entry) => (
                  <span key={entry.type + entry.item.id} className={`h-1.5 w-1.5 rounded-full ${dotOf(entry)}`} />
                ))}
              </span>
            </button>
          )
        })}
      </div>

      <div className="mt-2 flex shrink-0 items-center justify-between border-t border-border pt-1">
        <h3 className="text-sm font-semibold text-foreground-secondary">{dayName(day)}</h3>
        {onCreateEvent && (
          <button
            type="button"
            onClick={() => onCreateEvent(day)}
            className="-mr-2 flex h-11 items-center gap-1.5 px-2 text-sm font-medium text-event-text"
            data-testid="add-event"
          >
            <Plus className="h-4 w-4" />
            Event
          </button>
        )}
      </div>

      <ul className="min-h-0 flex-1 space-y-2 overflow-y-auto overscroll-contain pb-3" data-testid="day-items">
        {listed.map((entry) => {
          const { type, item } = entry
          const project = projects?.get(item.projectId ?? 0)
          const long = item.startDate && item.endDate && item.startDate !== item.endDate
          const about = [project?.name, long && `${shortDay(item.startDate)} to ${shortDay(item.endDate)}`].filter(Boolean).join(' · ')
          return (
            <li key={type + item.id}>
              <button
                type="button"
                data-task-item="true"
                data-holdable
                data-part={type === 'event' ? 'calendar-event' : 'calendar-task'}
                data-priority={type === 'task' ? item.priority : undefined}
                onClick={() => onSelectItem(item.id, type)}
                onTouchStart={(e) => startDrag(e, entry)}
                className={`flex min-h-12 w-full items-center gap-3 rounded-xl border px-3 py-2 text-left ${
                  type === 'event' ? 'border-event/40 bg-event/10' : 'border-border bg-card/60'
                } ${drag?.entry.item === item ? 'opacity-40' : ''}`}
              >
                <span className={`h-2.5 w-2.5 shrink-0 rounded-full ${dotOf(entry)}`} />
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium text-foreground-secondary">{item.title}</span>
                  {about && <span className="block truncate text-xs text-muted-foreground">{about}</span>}
                </span>
                {canMove(item) && <GripVertical className="h-4 w-4 shrink-0 text-muted-foreground-subtle" aria-hidden />}
              </button>
            </li>
          )
        })}
        {listed.length === 0 && <li className="py-6 text-center text-sm text-muted-foreground">Nothing on this day.</li>}
      </ul>

      {drag && (
        <div
          className="pointer-events-none fixed z-50 flex max-w-52 -translate-x-1/2 -translate-y-[160%] items-center gap-2 rounded-full border border-border bg-popover px-3 py-2 text-sm font-medium shadow-xl"
          style={{ left: Math.min(Math.max(drag.at.x, 110), window.innerWidth - 110), top: drag.at.y }}
          data-testid="day-drag"
        >
          <span className={`h-2.5 w-2.5 shrink-0 rounded-full ${dotOf(drag.entry)}`} />
          <span className="truncate">{drag.over ? shortDay(drag.over) : drag.entry.item.title}</span>
        </div>
      )}
    </div>
  )
}
