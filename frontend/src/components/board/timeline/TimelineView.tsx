import { Fragment, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { User as UserIcon } from 'lucide-react'
import type { Member } from '@app-types/workgroup'
import type { Drawer } from '@app-types/drawer'
import type { TimelineDetails } from '@api/board/timelineAPI'
import type { ProjectTag, ProjectTags } from '@lib/projectTags'
import { UserAvatar } from '@components/shared/UserAvatar'
import { usernameToColor } from '@lib/avatarColor'
import { priorityStyle } from '@lib/priorityStyles'
import {
  GROUPINGS,
  PERSONAL_GROUPINGS,
  ZOOMS,
  loadGrouping,
  loadZoom,
  mondays,
  months,
  saveGrouping,
  saveZoom,
  shortDate,
  taskSpan,
  timelineRange,
  toDay,
  today,
} from '@lib/timeline'
import { availableCutoff, cutoffDay, loadCutoff, saveCutoff, type Cutoff } from '@lib/timelineCutoff'
import type { CalendarEvent } from '../CalendarView'
import type { Task } from '../KanbanView'
import { CutoffControls } from './CutoffControls'
import { TimelineControls } from './TimelineControls'
import { groupTasks, type ProgressStep } from './groupTasks'
import { useTimelineDetails } from './useTimelineDetails'

interface Props {
  /** Must stay the same function between renders. */
  loadDetails: () => Promise<TimelineDetails>
  /** Given when there are several, to tell them apart and to group by them. */
  projects?: ProjectTags
  /** Every task there is. The range of dates ignores the filters, so filtering doesn't move it. */
  tasks: Task[]
  isTaskVisible: (task: Task) => boolean
  events: CalendarEvent[]
  /** In order, to group by progress. */
  steps: ProgressStep[]
  /** Of every project shown. */
  drawers: Drawer[]
  members: Member[]
  selectedItemId: string | null
  selectedItemType: 'task' | 'event' | null
  onSelectItem: (id: string, type: 'task' | 'event') => void
}

const MONTH_ROW = 24
const WEEK_ROW = 24
const EVENT_ROW = 22
const EVENT_LABEL_MAX = 150
/** Space at its left when the timeline is shown from an event. */
const EVENT_MARGIN = 24
/** Narrower bars have no room for their progress text. */
const BAR_TEXT_MIN = 44

/** Tasks as bars over time, in groups, with a vertical line for each event and one for today. */
export function TimelineView({
  loadDetails,
  projects,
  tasks,
  isTaskVisible,
  events,
  steps,
  drawers,
  members,
  selectedItemId,
  selectedItemType,
  onSelectItem,
}: Props) {
  const personal = projects !== undefined
  const [grouping, setGrouping] = useState(() => loadGrouping(personal))
  const [zoom, setZoom] = useState(loadZoom)
  const [savedCutoff, setSavedCutoff] = useState(loadCutoff)
  const { details, failed } = useTimelineDetails(loadDetails, tasks)
  const scrollerRef = useRef<HTMLDivElement>(null)
  const [viewportWidth, setViewportWidth] = useState(0)

  useEffect(() => {
    const observer = new ResizeObserver(([entry]) => setViewportWidth(entry.contentRect.width))
    observer.observe(scrollerRef.current!)
    return () => observer.disconnect()
  }, [])

  const now = today()
  const dayWidth = ZOOMS.find((z) => z.id === zoom)!.dayWidth

  const cutoff = availableCutoff(savedCutoff, events)
  /** The first day shown, or null to show everything. */
  const from = cutoffDay(cutoff, events, now)

  function changeCutoff(next: Cutoff) {
    setSavedCutoff(next)
    saveCutoff(next)
  }

  const datedEvents = useMemo(
    () =>
      events
        .map((event) => ({ event, day: toDay(event.startDate) }))
        .filter((e): e is { event: CalendarEvent; day: number } => e.day !== null)
        .filter((e) => from === null || e.day >= from)
        .sort((a, b) => a.day - b.day),
    [events, from],
  )
  const recentTasks = useMemo(
    () =>
      tasks.filter((task) => {
        const span = taskSpan(task)
        return from === null || span === null || span.end >= from
      }),
    [tasks, from],
  )
  const range = useMemo(() => {
    const spans = recentTasks.map(taskSpan).filter((span) => span !== null)
    const days = [...spans.flatMap((span) => [span.start, span.end]), ...datedEvents.map((e) => e.day)]
    // At least as many days as fit on screen, so there is no gap at the right.
    return timelineRange(days, now, Math.ceil(viewportWidth / dayWidth))
  }, [recentTasks, datedEvents, now, viewportWidth, dayWidth])

  const width = (range.end - range.start + 1) * dayWidth
  /** Left edge of a day. */
  const x = (day: number) => (day - range.start) * dayWidth
  const middle = (day: number) => x(day) + dayWidth / 2

  const weeks = mondays(range.start, range.end)
  const monthList = months(range.start, range.end)
  // Zoomed out there is no room for a date per week.
  const gridDays = zoom === 'month' ? monthList.map((month) => month.start) : weeks

  const shownEvents = placeEvents(
    datedEvents.filter((e) => e.day >= range.start && e.day <= range.end),
    dayWidth,
  )
  const eventRows = Math.max(1, ...shownEvents.map((e) => e.row + 1))
  const datesHeight = MONTH_ROW + (zoom === 'month' ? 0 : WEEK_ROW)
  const headerHeight = datesHeight + eventRows * EVENT_ROW + 4

  const hidden = tasks.filter(isTaskVisible).length - recentTasks.filter(isTaskVisible).length
  const groups = groupTasks(recentTasks.filter(isTaskVisible), grouping, { members, steps, drawers, projects, details })

  const isDone = (task: Task) => details?.doneColumnIds.has(task.columnId) ?? false

  function scrollToToday(behavior: ScrollBehavior) {
    const scroller = scrollerRef.current
    if (!scroller) return
    // A third of the way in, to see more of what comes next.
    scroller.scrollTo({ left: middle(now) - scroller.clientWidth / 3, behavior })
  }

  const eventDay = cutoff.kind === 'event' ? from : null

  // Keeps today in sight when the scale changes, or when an earlier date moves everything.
  // Showing from an event starts at the event instead.
  useLayoutEffect(() => {
    if (eventDay === null) scrollToToday('instant')
    else scrollerRef.current?.scrollTo({ left: middle(eventDay) - EVENT_MARGIN, behavior: 'instant' })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [zoom, range.start, eventDay])

  return (
    <div className="flex min-h-0 flex-1 flex-col [container-type:inline-size]" data-testid="timeline-view" data-part="timeline">
      <TimelineControls
        groupings={personal ? PERSONAL_GROUPINGS : GROUPINGS}
        grouping={grouping}
        onGroupingChange={(next) => {
          setGrouping(next)
          saveGrouping(next, personal)
        }}
        zoom={zoom}
        onZoomChange={(next) => {
          setZoom(next)
          saveZoom(next)
        }}
        onToday={() => scrollToToday('smooth')}
      />

      <CutoffControls cutoff={cutoff} onChange={changeCutoff} events={events} now={now} />

      {failed && (
        <p className="mb-3 text-xs text-destructive">
          {details
            ? 'Could not refresh the objectives and checklists.'
            : 'Could not load the objectives and checklists of the tasks.'}
        </p>
      )}

      <div
        ref={scrollerRef}
        className="relative max-h-[calc(100vh-15rem)] min-h-[20rem] overflow-auto overscroll-contain max-md:mb-3 max-md:max-h-none max-md:min-h-0 max-md:flex-1 rounded-xl border border-border bg-background [--names:8.5rem] [@container(min-width:40rem)]:[--names:17rem]"
      >
        <div className="relative min-h-full" style={{ width: `calc(var(--names) + ${width}px)` }}>
          {/* Lines behind the bars */}
          <div className="pointer-events-none absolute inset-y-0" style={{ left: 'var(--names)', width }}>
            {gridDays.map((day) => (
              <div key={day} className="absolute inset-y-0 w-px bg-border/70" style={{ left: x(day) }} />
            ))}
            {shownEvents.map(({ event, day }) => (
              <div
                key={event.id}
                className={`absolute inset-y-0 border-l border-dashed ${
                  selectedItemType === 'event' && selectedItemId === event.id ? 'border-event' : 'border-event/60'
                }`}
                style={{ left: middle(day) }}
                data-testid="timeline-event-line"
              />
            ))}
          </div>

          <div className="sticky top-0 z-40 flex border-b border-border bg-card" style={{ height: headerHeight }}>
            <div className="sticky left-0 z-20 flex w-[var(--names)] shrink-0 items-end border-r border-border bg-card px-3 pb-1.5 text-xs font-medium text-muted-foreground">
              Tasks
            </div>
            {/* Not overflow-hidden: that would stop the month names from sticking. */}
            <div className="relative overflow-clip" style={{ width }}>
              {monthList.map((month) => (
                <div
                  key={month.start}
                  className="absolute top-0 border-l border-border text-xs font-semibold text-foreground-secondary"
                  style={{ left: x(month.start), width: (month.end - month.start + 1) * dayWidth, height: MONTH_ROW }}
                >
                  <span className="sticky left-[var(--names)] inline-block max-w-full truncate px-1.5 leading-6">
                    {month.label}
                  </span>
                </div>
              ))}
              {zoom !== 'month' &&
                weeks.map((day) => (
                  <span
                    key={day}
                    className="absolute border-l border-border px-1.5 text-[11px] leading-6 tabular-nums text-muted-foreground"
                    style={{ left: x(day), top: MONTH_ROW }}
                  >
                    {shortDate(day)}
                  </span>
                ))}
              {shownEvents.map(({ event, day, row }) => (
                <button
                  key={event.id}
                  type="button"
                  data-task-item="true"
                  onClick={() => onSelectItem(event.id, 'event')}
                  title={`${event.title} (${shortDate(day)})`}
                  className={`absolute z-10 flex items-center gap-1 rounded bg-card pr-1 text-[11px] text-event-text hover:underline ${
                    selectedItemType === 'event' && selectedItemId === event.id ? 'font-bold' : ''
                  }`}
                  style={{
                    left: middle(day) - 5,
                    top: datesHeight + row * EVENT_ROW,
                    height: EVENT_ROW,
                    maxWidth: EVENT_LABEL_MAX,
                  }}
                >
                  <span className="m-px h-2 w-2 shrink-0 rotate-45 bg-event" />
                  <span className="truncate">{event.title}</span>
                </button>
              ))}
              <div className="absolute bottom-0 w-0.5 -translate-x-1/2 bg-assignee" style={{ left: middle(now), top: MONTH_ROW }} />
              <span
                className="absolute top-1 -translate-x-1/2 rounded-full bg-assignee px-1.5 text-[10px] font-semibold leading-4 text-white"
                style={{ left: middle(now) }}
              >
                Today
              </span>
            </div>
          </div>

          {groups.map((group) => {
            const done = group.tasks.filter(isDone).length
            return (
              <Fragment key={group.id}>
                <div className="relative flex h-9 border-b border-border bg-muted/60" data-testid="timeline-group-row">
                  <div className="sticky left-0 z-30 flex w-[var(--names)] shrink-0 items-center gap-2 border-r border-border bg-muted px-3 text-xs">
                    {group.member && <PersonAvatar member={group.member} />}
                    {(group.color || group.dotClass) && (
                      <span
                        className={`h-2.5 w-2.5 shrink-0 rounded-full ${group.dotClass ?? ''}`}
                        style={group.color ? { background: group.color } : undefined}
                      />
                    )}
                    <span className="truncate font-semibold text-foreground" title={group.name}>
                      {group.name}
                    </span>
                    {details && (
                      <span className="ml-auto shrink-0 tabular-nums text-muted-foreground" title="Tasks done">
                        {done}/{group.tasks.length}
                      </span>
                    )}
                  </div>
                </div>

                {group.tasks.map((task) => (
                  <TaskRow
                    key={task.id}
                    task={task}
                    project={projects?.get(task.projectId ?? 0)}
                    member={members.find((m) => m.id === task.assignee?.id) ?? task.assignee}
                    done={isDone(task)}
                    checklist={details?.tasks.get(task.id)?.checklist}
                    selected={selectedItemType === 'task' && selectedItemId === task.id}
                    onSelect={() => onSelectItem(task.id, 'task')}
                    place={(start, end) => ({
                      left: `calc(var(--names) + ${x(start) + 1}px)`,
                      width: Math.max((end - start + 1) * dayWidth - 2, 4),
                    })}
                  />
                ))}
              </Fragment>
            )
          })}

          {groups.length === 0 && (
            <p className="sticky left-0 w-fit p-6 text-sm text-muted-foreground">
              {tasks.length === 0
                ? 'There are no tasks yet.'
                : hidden > 0
                  ? 'Every task ended before the chosen date.'
                  : 'No task matches the filters.'}
            </p>
          )}

          {hidden > 0 && from !== null && (
            <p className="sticky left-0 z-30 flex w-fit items-center gap-2 px-3 py-2.5 text-xs text-muted-foreground" data-testid="timeline-hidden">
              {hidden} {hidden === 1 ? 'task' : 'tasks'} ended before {shortDate(from)}
              <button
                type="button"
                onClick={() => changeCutoff({ kind: 'start' })}
                className="font-medium text-foreground underline-offset-2 hover:underline"
              >
                Show all
              </button>
            </p>
          )}

          <div
            className="pointer-events-none absolute inset-y-0 z-20 w-0.5 -translate-x-1/2 bg-assignee"
            style={{ left: `calc(var(--names) + ${middle(now)}px)` }}
            data-testid="timeline-today"
          />
        </div>
      </div>
    </div>
  )
}

interface TaskRowProps {
  task: Task
  project?: ProjectTag
  member?: Member
  done: boolean
  checklist?: { total: number; done: number }
  selected: boolean
  onSelect: () => void
  place: (start: number, end: number) => { left: string; width: number }
}

function TaskRow({ task, project, member, done, checklist, selected, onSelect, place }: TaskRowProps) {
  const span = taskSpan(task)
  const style = priorityStyle(task.priority)
  const steps = checklist && checklist.total > 0 ? checklist : null
  const bar = span && place(span.start, span.end)
  const progress = done ? 1 : steps ? steps.done / steps.total : 0
  const text = done ? 'Done' : steps ? `${steps.done}/${steps.total}` : ''

  return (
    <div className="group relative flex h-10 border-b border-border/60" data-testid="timeline-task-row">
      <button
        type="button"
        data-task-item="true"
        onClick={onSelect}
        title={task.title}
        className={`sticky left-0 z-30 flex w-[var(--names)] shrink-0 items-center gap-2 border-r border-border px-3 text-left text-xs group-hover:bg-accent ${
          selected ? 'bg-accent font-semibold text-foreground' : 'bg-background text-foreground-secondary'
        }`}
      >
        {project && (
          <span title={project.name} className="h-2 w-2 shrink-0 rounded-full" style={{ background: project.color }} />
        )}
        <span className="min-w-0 flex-1 truncate">{task.title}</span>
        {/* No room for it next to the name on phones. */}
        <span className="contents max-md:hidden">
          <PersonAvatar member={member} />
        </span>
      </button>

      {span && bar ? (
        <button
          type="button"
          data-task-item="true"
          onClick={onSelect}
          title={`${task.title} (${shortDate(span.start)} - ${shortDate(span.end)})${text ? `, ${text}` : ''}`}
          aria-label={task.title}
          className={`absolute top-2 block h-6 overflow-hidden rounded-md border bg-background text-left ${
            selected ? 'ring-2 ring-foreground ring-offset-1 ring-offset-background' : ''
          }`}
          style={bar}
          data-testid="timeline-bar"
          data-part="timeline-bar"
        >
          <span className={`absolute -inset-px rounded-md border ${style.soft}`} />
          <span className={`absolute inset-y-0 left-0 opacity-40 ${style.dot}`} style={{ width: `${progress * 100}%` }} />
          <span className="relative block whitespace-nowrap px-2 text-[11px] font-semibold leading-[22px] tabular-nums text-foreground">
            {bar.width >= BAR_TEXT_MIN && text}
          </span>
        </button>
      ) : (
        <span className="sticky left-[var(--names)] self-center px-3 text-[11px] italic text-muted-foreground-subtle">
          No dates
        </span>
      )}
    </div>
  )
}

function PersonAvatar({ member }: { member?: Member }) {
  if (!member) {
    return (
      <span title="Unassigned" className="shrink-0">
        <UserIcon className="h-6 w-6 rounded-full border border-dashed border-border-hover p-1 text-muted-foreground" />
      </span>
    )
  }
  return (
    <span title={member.username} className="shrink-0">
      <UserAvatar
        username={member.username}
        profilePicture={member.profilePicture ?? null}
        avatarColor={usernameToColor(member.username)}
        className="h-6 w-6"
      />
    </span>
  )
}

/** Gives each event the first row of the header where its name doesn't cover the previous one. */
function placeEvents<T extends { event: CalendarEvent; day: number }>(events: T[], dayWidth: number) {
  const rowEnds: number[] = []
  return events.map((item) => {
    const left = item.day * dayWidth
    let row = rowEnds.findIndex((end) => end <= left)
    if (row === -1) row = rowEnds.length
    rowEnds[row] = left + Math.min(EVENT_LABEL_MAX, 28 + item.event.title.length * 7)
    return { ...item, row }
  })
}
